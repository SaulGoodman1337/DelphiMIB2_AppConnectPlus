# Keine REQUIRES-Liste: die main-Komponente haengt damit an allen IDF-Komponenten
# (TWAI-Legacy-Treiber, esp_http_server, app_update, fatfs, esp_adc, esp_wifi).
idf_component_register(SRCS "main.c" "bap.c" "vze.c" "cfg.c" "vlog.c" "web.c" "board.c"
                       INCLUDE_DIRS ".")
target_compile_options(${COMPONENT_LIB} PRIVATE -Wall -Wextra -Wno-unused-parameter
    # Legacy-TWAI-Treiber (driver/twai.h) ist in IDF 6 nur als veraltet markiert; die WiCAN-Basis nutzt ihn ebenso
    -Wno-cpp)
