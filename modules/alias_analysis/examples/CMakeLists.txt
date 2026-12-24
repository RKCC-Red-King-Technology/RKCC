cmake_minimum_required(VERSION 3.16)
project(rkcc_external_consumer_demo LANGUAGES CXX)

add_subdirectory(.. alias_analysis_build)

add_executable(external_alias_demo alias_analysis_demo.cpp)
target_link_libraries(external_alias_demo PRIVATE rkcc::alias_analysis)
