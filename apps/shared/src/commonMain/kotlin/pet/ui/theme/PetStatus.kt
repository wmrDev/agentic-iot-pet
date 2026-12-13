package pet.ui.theme

import kotlin.math.roundToInt

/**
 * Estado del enlace con la mascota, tal como lo resume el chip. Es un modelo de
 * presentación: lo calculan las pantallas a partir del estado de sus presentadores.
 */
enum class PetLinkStatus { CONNECTED, CHECKING, OFFLINE, IDENTITY_CHANGED, ERROR, UNPAIRED }

/** Texto corto del chip. */
fun PetLinkStatus.label(): String = when (this) {
    PetLinkStatus.CONNECTED -> "Conectada"
    PetLinkStatus.CHECKING -> "Consultando"
    PetLinkStatus.OFFLINE -> "Sin conexión"
    PetLinkStatus.IDENTITY_CHANGED -> "Identidad cambiada"
    PetLinkStatus.ERROR -> "Con problemas"
    PetLinkStatus.UNPAIRED -> "Sin emparejar"
}

/** Tono de color del chip; el icono y el texto dicen lo mismo sin depender del color. */
fun PetLinkStatus.tone(): PetTone = when (this) {
    PetLinkStatus.CONNECTED -> PetTone.SUCCESS
    PetLinkStatus.CHECKING -> PetTone.INFO
    PetLinkStatus.OFFLINE -> PetTone.WARNING
    PetLinkStatus.IDENTITY_CHANGED -> PetTone.DANGER
    PetLinkStatus.ERROR -> PetTone.DANGER
    PetLinkStatus.UNPAIRED -> PetTone.NEUTRAL
}

/** Icono del chip: distinto para cada estado. */
fun PetLinkStatus.glyph(): PetGlyph = when (this) {
    PetLinkStatus.CONNECTED -> PetGlyph.CHECK
    PetLinkStatus.CHECKING -> PetGlyph.CLOCK
    PetLinkStatus.OFFLINE -> PetGlyph.OFFLINE
    PetLinkStatus.IDENTITY_CHANGED -> PetGlyph.LOCK
    PetLinkStatus.ERROR -> PetGlyph.WARNING
    PetLinkStatus.UNPAIRED -> PetGlyph.LINK
}

/** Avance del temporizador entre 0 y 1. Sin duración válida devuelve 0. */
fun studyProgress(elapsedMs: Long, targetMs: Long): Float =
    if (targetMs <= 0) 0f else (elapsedMs.toFloat() / targetMs).coerceIn(0f, 1f)

/** Minutos y segundos, como en la pantalla anterior: «25:00». */
fun clockText(milliseconds: Long): String {
    val safe = milliseconds.coerceAtLeast(0)
    return "${safe / 60_000}:${(safe / 1_000 % 60).toString().padStart(2, '0')}"
}

/** Porcentaje redondeado con espacio, como pide la norma de la RAE: «42 %». */
fun percentText(value: Double): String = "${(value * 100).roundToInt()} %"

/** Nivel de sonido relativo; `null` significa que la placa no envió lectura. */
fun soundLevelText(level: Double?): String = level?.let(::percentText) ?: "Sin lectura"
