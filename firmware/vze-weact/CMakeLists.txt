# VZE-Kamera-Responder fuer das WeAct CAN485 DevBoard V1 (ESP32), ESP-IDF 6.0.x
cmake_minimum_required(VERSION 3.16)
if(DEFINED ENV{FW_VERSION})
    set(PROJECT_VER "$ENV{FW_VERSION}")
else()
    set(PROJECT_VER "dev")
endif()
include($ENV{IDF_PATH}/tools/cmake/project.cmake)
project(vze-weact)
