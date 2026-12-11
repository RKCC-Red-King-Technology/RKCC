cmake_minimum_required(VERSION 3.16)

project(rkcc_alias_analysis
    VERSION 0.1.0
    DESCRIPTION "RKCC Alias Analysis Engine"
    LANGUAGES CXX
)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

include(CTest)

if(BUILD_TESTING)
    add_executable(alias_analysis_smoke_test
        tests/smoke_test.cpp
    )

    if(MSVC)
        target_compile_options(alias_analysis_smoke_test PRIVATE /W4)
    else()
        target_compile_options(alias_analysis_smoke_test PRIVATE -Wall -Wextra -Wpedantic)
    endif()

    add_test(
        NAME alias_analysis_smoke_test
        COMMAND alias_analysis_smoke_test
    )
endif()
