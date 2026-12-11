# RKCC Alias Analysis Engine

## Overview

`modules/alias_analysis/` is an independent C++17 module inside the Red King Compiler Collection (RKCC) for static Alias Analysis and Three-Address Code (TAC) generation.

## Original Mentor Requirements

1. Implement Alias Analysis in C/C++.
2. Provide a reusable `#include` header file callable from C++ programs.
3. Generate Three-Address Code (TAC) as output.

## Current Development Status

**Phase 0 — Initial Module Setup**

- The compiler frontend, IR/TAC generator, Points-to Analysis, Alias Analysis engine, and public header (`alias_analysis.h`) are **not yet implemented**.
- Only the minimal module directory, CMake/CTest configuration, and C++17 toolchain smoke test exist at this stage.

## Proposed Technical Configuration

- **Parent Project:** RKCC
- **Module Location:** `modules/alias_analysis/`
- **Language:** C++17
- **Build System:** CMake (`>= 3.16`)
- **Testing:** CTest
- **Initial Dependencies:** C++ Standard Library only

## Build and Test Instructions

Out-of-source CMake + CTest build from the RKCC repository root:

```bash
cmake -S modules/alias_analysis -B modules/alias_analysis/build
cmake --build modules/alias_analysis/build
ctest --test-dir modules/alias_analysis/build --output-on-failure
```

For multi-configuration generators (such as Visual Studio):

```bash
cmake --build modules/alias_analysis/build --config Debug
ctest --test-dir modules/alias_analysis/build -C Debug --output-on-failure
```

## Known Limitations

- No C/C++ lexer, parser, AST, semantic analyzer, TAC generator, CFG, points-to model, or alias analysis algorithms are implemented yet.
- The current `smoke_test.cpp` validates only the C++17 compiler toolchain and test harness baseline.
