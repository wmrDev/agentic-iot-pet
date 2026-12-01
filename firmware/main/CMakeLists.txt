idf_component_register(SRCS "main.c" "pet_app.c" "study_session.c" "gestures.c" "pet_state.c"
                            "sound_reaction.c" "telemetry.c" "events.c" "settings.c"
                            "sensors.c" "pin_check.c" "audio.c" "sounds_pcm.c"
                            "identity.c" "credentials.c" "provisioning.c" "net.c" "api.c" "pairing.c"
                            "authority.c" "display.c" "oled.c"
                       INCLUDE_DIRS "."
                       PRIV_REQUIRES esp_system esp_hw_support esp_timer spi_flash nvs_flash
                                     esp_driver_gpio esp_driver_i2s esp_driver_i2c esp_driver_usb_serial_jtag
                                     esp_wifi esp_event esp_netif esp_https_server mbedtls json lwip)
