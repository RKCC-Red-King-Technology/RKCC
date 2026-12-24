#pragma once

#include "ir/ir_operand.h"
#include "points_to/pointer_state.h"

#include <cstddef>
#include <cstdint>
#include <map>
#include <optional>
#include <string>

namespace rkcc::alias {

// Identifies a pointer-valued variable or IR temporary without relying on
// mutable strings, keeping SymbolId and TempId namespaces distinct.
struct PointerId {
    enum class Kind {
        Symbol,
        Temporary,
    };

    Kind kind = Kind::Symbol;
    std::uint32_t rawId = 0;

    static constexpr PointerId fromSymbol(SymbolId symbolId) noexcept {
        return PointerId{Kind::Symbol, symbolId};
    }

    static constexpr PointerId fromTemporary(TempId tempId) noexcept {
        return PointerId{Kind::Temporary, tempId};
    }

    static std::optional<PointerId> fromOperand(const IROperand& operand) noexcept {
        if (!operand.type().isPointer()) {
            return std::nullopt;
        }
        if (const auto* sym = operand.asSymbol()) {
            return sym->id != kInvalidSymbolId
                       ? std::optional<PointerId>(fromSymbol(sym->id))
                       : std::nullopt;
        }
        if (const auto* temp = operand.asTemporary()) {
            return temp->id != kInvalidTempId
                       ? std::optional<PointerId>(fromTemporary(temp->id))
                       : std::nullopt;
        }
        return std::nullopt;
    }

    constexpr bool isValid() const noexcept { return rawId != 0; }
    constexpr bool isSymbol() const noexcept { return kind == Kind::Symbol; }
    constexpr bool isTemporary() const noexcept { return kind == Kind::Temporary; }

    constexpr bool operator==(const PointerId& other) const noexcept {
        return kind == other.kind && rawId == other.rawId;
    }

    constexpr bool operator!=(const PointerId& other) const noexcept {
        return !(*this == other);
    }

    constexpr bool operator<(const PointerId& other) const noexcept {
        if (kind != other.kind) {
            return static_cast<int>(kind) < static_cast<int>(other.kind);
        }
        return rawId < other.rawId;
    }
};

// Program-point mapping from active PointerIds to conservative PointerStates,
// plus lexical lifetime status for registered abstract memory locations.
class PointsToState {
public:
    void setDeclaredUninitialized(PointerId ptr);
    void assignState(PointerId ptr, const PointerState& state);
    void deactivatePointer(PointerId ptr);

    void markLocationLive(MemoryLocationId loc);
    void markLocationExpired(MemoryLocationId loc);

    bool isDeclared(PointerId ptr) const noexcept;
    const PointerState* findPointerState(PointerId ptr) const noexcept;
    PointerState pointerStateOrUndeclared(PointerId ptr) const;

    bool isLocationLive(MemoryLocationId loc) const noexcept;
    bool hasExpiredLocation(MemoryLocationId loc) const noexcept;

    const std::map<PointerId, PointerState>& pointerStates() const noexcept {
        return pointerStates_;
    }
    const std::map<MemoryLocationId, bool>& locationLiveness() const noexcept {
        return locationLiveness_;
    }

    bool empty() const noexcept { return pointerStates_.empty(); }
    std::size_t pointerCount() const noexcept { return pointerStates_.size(); }

    bool operator==(const PointsToState& other) const noexcept {
        return pointerStates_ == other.pointerStates_ &&
               locationLiveness_ == other.locationLiveness_;
    }

    bool operator!=(const PointsToState& other) const noexcept {
        return !(*this == other);
    }

private:
    std::map<PointerId, PointerState> pointerStates_;
    std::map<MemoryLocationId, bool> locationLiveness_;
};

} // namespace rkcc::alias
