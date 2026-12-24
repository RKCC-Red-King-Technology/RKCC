#pragma once

#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_program.h"
#include "memory/abstract_memory_model.h"

namespace rkcc::alias {

// Builds a deterministic AbstractMemoryModel directly from validated IRFunction
// symbol metadata, assigning distinct locations to every SymbolId (including shadows).
class MemoryModelBuilder {
public:
    explicit MemoryModelBuilder(DiagnosticEngine& diagnostics) noexcept;

    bool buildForFunction(const IRFunction& function, AbstractMemoryModel& outModel);

private:
    DiagnosticEngine& diagnostics_;
};

} // namespace rkcc::alias
