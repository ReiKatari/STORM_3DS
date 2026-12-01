set(MEDNAFEN_VB_SOURCES
    compat/compat_snprintf.c
    compat/compat_strl.c
    mednafen/settings.c
    mednafen/state.c
    mednafen/sound/Blip_Buffer.c
    mednafen/hw_cpu/v810/fpu-new/softfloat.c
    mednafen/hw_cpu/v810/v810_cpu.cpp
    mednafen/vb/input.c
    mednafen/vb/timer.c
    mednafen/vb/vip.c
    mednafen/vb/vsu.c
    vb_games.cpp
)

add_library(storm_virtualboy STATIC
    ${MEDNAFEN_VB_SOURCES}
    vb_rom_info.h
    vb_rom_info.cpp
    vb_core.h
    vb_core.cpp
    vb_stereo_presenter.h
    vb_stereo_presenter.cpp
)

target_include_directories(storm_virtualboy PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${CMAKE_CURRENT_SOURCE_DIR}/compat"
    "${CMAKE_CURRENT_SOURCE_DIR}/mednafen"
    "${CMAKE_CURRENT_SOURCE_DIR}/mednafen/include"
)

target_compile_definitions(storm_virtualboy PRIVATE
    LSB_FIRST=1
    NEED_BLIP=1
    NEED_BPP=32
    WANT_32BPP=1
    HAVE_STDINT_H=1
    INLINE=inline
    MDFN_PSS_STYLE=1
    MEDNAFEN_VERSION="0.9.31"
    MEDNAFEN_VERSION_NUMERIC=931
    STDC_HEADERS=1
    __STDC_LIMIT_MACROS=1
    __LIBRETRO__=1
    STORM_VB_EMBEDDED=1
)

if (MSVC)
    set_source_files_properties(${MEDNAFEN_VB_SOURCES} PROPERTIES
        COMPILE_OPTIONS "/W0;/wd4062;/wd4189;/wd4265;/wd4388;/wd4389;/wd4456;/wd4457;/wd4459;/wd4505;/wd4547;/wd4549;/wd4555;/wd4826;/wd5038;/wd5233;/wd5245;/WX-"
    )
else()
    set_source_files_properties(${MEDNAFEN_VB_SOURCES} PROPERTIES
        COMPILE_OPTIONS "-w;-Wno-error"
    )
endif()

target_link_libraries(storm_virtualboy PRIVATE citra_common cryptopp)

if (NOT ANDROID AND ENABLE_QT)
    add_executable(storm_vb_smoke_test EXCLUDE_FROM_ALL vb_smoke_test.cpp)
    target_link_libraries(storm_vb_smoke_test PRIVATE storm_virtualboy citra_common)
endif()
