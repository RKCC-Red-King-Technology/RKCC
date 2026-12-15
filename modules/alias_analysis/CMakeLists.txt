cmake_minimum_required(VERSION 3.16)

project(rkcc_alias_analysis
    VERSION 0.1.0
    DESCRIPTION "RKCC Alias Analysis Engine"
    LANGUAGES CXX
)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

add_library(rkcc_alias_analysis STATIC
    src/source/source_manager.cpp
    src/diagnostics/diagnostic_engine.cpp
    src/lexer/token.cpp
    src/lexer/lexer.cpp
    src/ast/ast.cpp
    src/ast/ast_printer.cpp
    src/parser/parser.cpp
    src/semantic/type.cpp
    src/semantic/symbol_table.cpp
    src/semantic/semantic_analyzer.cpp
    src/semantic/semantic_printer.cpp
    src/ir/ir_program.cpp
    src/ir/ir_builder.cpp
    src/ir/ir_validator.cpp
    src/ir/ir_generator.cpp
    src/ir/ir_printer.cpp
    src/tac/tac_naming.cpp
    src/tac/tac_formatter.cpp
    src/cfg/control_flow_graph.cpp
    src/cfg/cfg_validator.cpp
    src/cfg/cfg_builder.cpp
    src/cfg/cfg_printer.cpp
    src/memory/abstract_memory_model.cpp
    src/memory/memory_model_builder.cpp
    src/points_to/points_to_state.cpp
    src/points_to/points_to_analysis.cpp
    src/points_to/points_to_validator.cpp
    src/points_to/points_to_printer.cpp
)

# Keep internal headers private to the module; public API headers will live under include/ in Phase 9.
target_include_directories(rkcc_alias_analysis
    PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}/src
)

if(MSVC)
    target_compile_options(rkcc_alias_analysis PRIVATE /W4)
else()
    target_compile_options(rkcc_alias_analysis PRIVATE -Wall -Wextra -Wpedantic)
endif()

include(CTest)

if(BUILD_TESTING)
    function(rkcc_add_unit_test target_name source_file)
        add_executable(${target_name} ${source_file})
        target_link_libraries(${target_name} PRIVATE rkcc_alias_analysis)
        target_include_directories(${target_name} PRIVATE ${CMAKE_CURRENT_SOURCE_DIR}/src)
        if(MSVC)
            target_compile_options(${target_name} PRIVATE /W4)
        else()
            target_compile_options(${target_name} PRIVATE -Wall -Wextra -Wpedantic)
        endif()
        add_test(NAME ${target_name} COMMAND ${target_name})
    endfunction()

    add_executable(alias_analysis_smoke_test tests/smoke_test.cpp)
    if(MSVC)
        target_compile_options(alias_analysis_smoke_test PRIVATE /W4)
    else()
        target_compile_options(alias_analysis_smoke_test PRIVATE -Wall -Wextra -Wpedantic)
    endif()
    add_test(NAME alias_analysis_smoke_test COMMAND alias_analysis_smoke_test)

    rkcc_add_unit_test(source_manager_test tests/source_manager_test.cpp)
    rkcc_add_unit_test(diagnostic_engine_test tests/diagnostic_engine_test.cpp)
    rkcc_add_unit_test(lexer_test tests/lexer_test.cpp)
    rkcc_add_unit_test(ast_test tests/ast_test.cpp)
    rkcc_add_unit_test(parser_test tests/parser_test.cpp)
    rkcc_add_unit_test(type_system_test tests/type_system_test.cpp)
    rkcc_add_unit_test(symbol_table_test tests/symbol_table_test.cpp)
    rkcc_add_unit_test(semantic_analyzer_test tests/semantic_analyzer_test.cpp)
    rkcc_add_unit_test(ir_model_test tests/ir_model_test.cpp)
    rkcc_add_unit_test(ir_generator_test tests/ir_generator_test.cpp)
    rkcc_add_unit_test(ir_validator_test tests/ir_validator_test.cpp)
    rkcc_add_unit_test(tac_formatter_test tests/tac_formatter_test.cpp)
    rkcc_add_unit_test(tac_integration_test tests/tac_integration_test.cpp)
    rkcc_add_unit_test(cfg_model_test tests/cfg_model_test.cpp)
    rkcc_add_unit_test(cfg_builder_test tests/cfg_builder_test.cpp)
    rkcc_add_unit_test(cfg_validator_test tests/cfg_validator_test.cpp)
    rkcc_add_unit_test(cfg_integration_test tests/cfg_integration_test.cpp)
    rkcc_add_unit_test(memory_model_test tests/memory_model_test.cpp)
    rkcc_add_unit_test(points_to_state_test tests/points_to_state_test.cpp)
    rkcc_add_unit_test(points_to_analysis_test tests/points_to_analysis_test.cpp)
    rkcc_add_unit_test(points_to_validator_test tests/points_to_validator_test.cpp)
    rkcc_add_unit_test(points_to_integration_test tests/points_to_integration_test.cpp)
endif()
