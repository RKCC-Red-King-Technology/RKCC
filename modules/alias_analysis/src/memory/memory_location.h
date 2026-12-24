#pragma once

#include <cstdint>

namespace rkcc::alias {

// Stable identifier for an abstract runtime storage object (never a host address).
using MemoryLocationId = std::uint32_t;
inline constexpr MemoryLocationId kInvalidMemoryLocationId = 0;

enum class ObjectKind {
    StackScalar,
    StackPointer,
    Unknown,
    Null,
};

inline const char* toString(ObjectKind kind) noexcept {
    switch (kind) {
        case ObjectKind::StackScalar:
            return "StackScalar";
        case ObjectKind::StackPointer:
            return "StackPointer";
        case ObjectKind::Unknown:
            return "Unknown";
        case ObjectKind::Null:
            return "Null";
    }
    return "Unknown";
}

} // namespace rkcc::alias
