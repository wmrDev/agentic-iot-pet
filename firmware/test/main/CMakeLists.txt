# The logic under test lives in the product firmware (firmware/main) and is
# compiled here from the same files, not from copies.
idf_component_register(SRCS "test_pet_state.c"
                            "test_sound_telemetry.c"
                            "test_settings.c"
                            "test_pins.c"
                            "test_identity_https.c"
                            "test_pairing.c"
                            "test_control.c"
                            "test_events.c"
                            "../../main/study_session.c"
                            "../../main/gestures.c"
                            "../../main/pet_state.c"
                            "../../main/pet_app.c"
                            "../../main/sound_reaction.c"
                            "../../main/telemetry.c"
                            "../../main/events.c"
                            "../../main/settings.c"
                            "../../main/pin_check.c"
                            "../../main/identity.c"
                            "../../main/credentials.c"
                            "../../main/provisioning.c"
                            "../../main/net.c"
                            "../../main/api.c"
                            "../../main/pairing.c"
                            "../../main/authority.c"
                            "../../main/display.c"
                       INCLUDE_DIRS "../../main"
                       PRIV_REQUIRES unity esp_timer newlib nvs_flash esp_hw_support
                                     esp_driver_usb_serial_jtag esp_wifi esp_event esp_netif
                                     esp_https_server mbedtls json lwip)

# Preserve the existing Unity runner and execute this suite after it.
target_link_libraries(${COMPONENT_LIB} INTERFACE "-Wl,--wrap=app_main")
foreach(symbol httpd_ssl_start httpd_register_uri_handler httpd_register_err_handler
               httpd_req_get_hdr_value_str httpd_req_get_url_query_str httpd_resp_set_status
               httpd_resp_set_type httpd_resp_set_hdr httpd_resp_send)
    target_link_libraries(${COMPONENT_LIB} INTERFACE "-Wl,--wrap=${symbol}")
endforeach()

target_compile_definitions(${COMPONENT_LIB} PRIVATE PET_SECURE_NVS=\"nvs\")

set_source_files_properties(test_identity_https.c PROPERTIES
    COMPILE_DEFINITIONS "__wrap_app_main=run_identity_https_tests")
