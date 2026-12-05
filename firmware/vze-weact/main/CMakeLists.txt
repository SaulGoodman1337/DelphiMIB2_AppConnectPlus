idf_component_register(
    SRCS "main.c" "vze_bap.c" "ble_cmd.c" "board.c"
    INCLUDE_DIRS "."
    REQUIRES driver esp_driver_twai esp_driver_gpio esp_adc esp_timer nvs_flash fatfs sdmmc esp_driver_sdspi bt esp_pm)
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Wno-unused-parameter -Wno-cpp)
