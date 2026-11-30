#include "pet_state.h"

#include <string.h>

void pet_init(pet_state_t *p, uint32_t default_study_ms)
{
    memset(p, 0, sizeof(*p));
    study_init(&p->study);
    p->confirmation.state = CONFIRMATION_NONE;
    p->next_confirmation_id = 1;
    p->default_study_ms = default_study_ms;
}

static bool confirmation_pending(const pet_state_t *p)
{
    return p->confirmation.state == CONFIRMATION_PENDING;
}

static void cancel_confirmation(pet_state_t *p, int64_t at_ms)
{
    p->last_cancelled_confirmation_created_ms = p->confirmation.created_ms;
    p->last_confirmation_cancel_ms = at_ms;
    p->confirmation.state = CONFIRMATION_CANCELLED;
}

static void expire_if_due(pet_state_t *p, int64_t now_ms)
{
    if (confirmation_pending(p) && now_ms >= p->confirmation.expires_ms) {
        cancel_confirmation(p, p->confirmation.expires_ms);
    }
}

// True if a tap released at release_ms could still confirm: it came after the
// request and inside the window.
static bool released_in_window(const pet_state_t *p, int64_t release_ms)
{
    return release_ms > p->confirmation.created_ms && release_ms < p->confirmation.expires_ms;
}

// Time at which a tap gesture counts for confirmation: its final release. An
// inconsistent value (before the press or after now) falls back to now.
static int64_t tap_decision_ms(gesture_event_t event, int64_t now_ms)
{
    const int64_t release_ms = event.last_release_ms > event.release_ms
                                   ? event.last_release_ms : event.release_ms;
    if (release_ms < event.press_start_ms || release_ms > now_ms) {
        return now_ms;
    }
    return release_ms;
}

bool pet_request_confirmation(pet_state_t *p, uint32_t operation_id, uint32_t lease_epoch,
                              int64_t now_ms)
{
    expire_if_due(p, now_ms);
    if (confirmation_pending(p)) {
        return false;
    }
    p->confirmation = (confirmation_t){
        .id = p->next_confirmation_id++,
        .operation_id = operation_id,
        .lease_epoch = lease_epoch,
        .created_ms = now_ms,
        .expires_ms = now_ms + CONFIRMATION_TIMEOUT_MS,
        .state = CONFIRMATION_PENDING,
    };
    return true;
}

pet_action_t pet_tick(pet_state_t *p, int64_t now_ms, int64_t waiting_tap_release_ms)
{
    // The detector reports a waiting tap at most double_gap_ms after its
    // release (tap_max_ms more if a second press follows), so the delay is
    // bounded.
    const bool tap_in_flight = waiting_tap_release_ms != PET_NO_WAITING_TAP &&
                               confirmation_pending(p) &&
                               released_in_window(p, waiting_tap_release_ms);
    if (!tap_in_flight) {
        expire_if_due(p, now_ms);
    }
    return study_tick(&p->study, now_ms) ? PET_ACTION_STUDY_FINISHED : PET_ACTION_NONE;
}

void pet_on_epoch_change(pet_state_t *p, uint32_t current_epoch, int64_t now_ms)
{
    if (confirmation_pending(p) && p->confirmation.lease_epoch != current_epoch) {
        const int64_t expires_ms = p->confirmation.expires_ms;
        cancel_confirmation(p, now_ms < expires_ms ? now_ms : expires_ms);
    }
}

bool pet_set_alert_mode(pet_state_t *p, alert_mode_t mode)
{
    if (mode != ALERT_MODE_AUTO && mode != ALERT_MODE_MANUAL) {
        return false;
    }
    if (p->alert_mode == mode) {
        return false;
    }
    p->alert_mode = mode;
    return true;
}

bool pet_sound_reaction_alerts(const pet_state_t *p)
{
    return p->alert_mode == ALERT_MODE_AUTO;
}

// While a confirmation is pending, touches belong to it: they either confirm
// or do nothing, so one touch can never confirm and start something else.
static pet_action_t resolve_confirmation(pet_state_t *p, gesture_event_t event,
                                         uint32_t current_epoch, int64_t now_ms)
{
    if (event.kind != GESTURE_TAP && event.kind != GESTURE_DOUBLE_TAP) {
        return PET_ACTION_NONE;
    }
    if (p->confirmation.lease_epoch != current_epoch) {
        pet_on_epoch_change(p, current_epoch, now_ms);
        return PET_ACTION_NONE;
    }
    // A press that began before the request (for example the one that opened
    // a mode) cannot confirm; the user has to release and touch again.
    if (event.press_start_ms <= p->confirmation.created_ms) {
        return PET_ACTION_NONE;
    }
    p->confirmation.state = CONFIRMATION_APPLIED;
    return PET_ACTION_CONFIRM;
}

pet_action_t pet_on_gesture(pet_state_t *p, gesture_event_t event, uint32_t current_epoch,
                            int64_t now_ms)
{
    const bool is_tap = event.kind == GESTURE_TAP || event.kind == GESTURE_DOUBLE_TAP;
    const int64_t decision_ms = is_tap ? tap_decision_ms(event, now_ms) : now_ms;
    expire_if_due(p, decision_ms);

    // A gesture overlapping the cancelled window cannot fall through to study.
    if (is_tap && event.press_start_ms < p->last_confirmation_cancel_ms &&
        decision_ms > p->last_cancelled_confirmation_created_ms) {
        return PET_ACTION_NONE;
    }

    // Ending a hold always closes voice, even if a confirmation arrived meanwhile.
    if (event.kind == GESTURE_HOLD_END) {
        if (p->voice_requested) {
            p->voice_requested = false;
            return PET_ACTION_VOICE_RELEASE;
        }
        return PET_ACTION_NONE;
    }

    if (confirmation_pending(p)) {
        return resolve_confirmation(p, event, current_epoch, now_ms);
    }

    switch (event.kind) {
    case GESTURE_HOLD_START:
        p->voice_requested = true;
        return PET_ACTION_VOICE_REQUEST;
    case GESTURE_DOUBLE_TAP:
        if (study_pause(&p->study, now_ms) == STUDY_OK) {
            return PET_ACTION_STUDY_PAUSED;
        }
        if (study_resume(&p->study, now_ms) == STUDY_OK) {
            return PET_ACTION_STUDY_RESUMED;
        }
        return PET_ACTION_NONE;
    case GESTURE_TAP:
        if (p->study.phase == STUDY_PAUSED && study_finish(&p->study, now_ms) == STUDY_OK) {
            return PET_ACTION_STUDY_FINISHED;
        }
        if (study_start(&p->study, p->default_study_ms, now_ms) == STUDY_OK) {
            return PET_ACTION_STUDY_STARTED;
        }
        return PET_ACTION_NONE;
    default:
        return PET_ACTION_NONE;
    }
}
