#include "semantic/semantic_printer.h"

#include <iomanip>
#include <ostream>
#include <sstream>

namespace rkcc::alias {

void printSymbolTable(const SymbolTable& table, std::ostream& os) {
    os << std::left
       << std::setw(10) << "SymbolId"
       << std::setw(14) << "Name"
       << std::setw(8) << "Type"
       << std::setw(8) << "Scope"
       << "Location\n";
    os << "----------------------------------------------------\n";

    for (const auto& sym : table.symbols()) {
        if (sym == nullptr) {
            continue;
        }
        os << std::left
           << std::setw(10) << sym->id
           << std::setw(14) << sym->name
           << std::setw(8) << toString(sym->type)
           << std::setw(8) << sym->scopeId
           << sym->declarationRange.begin.line << ':' << sym->declarationRange.begin.column
           << '\n';
    }
}

std::string formatSymbolTable(const SymbolTable& table) {
    std::ostringstream oss;
    printSymbolTable(table, oss);
    return oss.str();
}

void printSemanticSummary(const SemanticResult& result, std::ostream& os) {
    os << "SemanticStatus: " << (result.success() ? "Valid" : "Failed") << '\n';
    printSymbolTable(result.symbolTable, os);
    os << "ResolvedIdentifiers:\n";
    for (const auto& res : result.resolutions) {
        os << "  " << res.name << " -> SymbolId(" << res.symbolId << ") : "
           << toString(res.type) << " @ "
           << res.range.begin.line << ':' << res.range.begin.column << '\n';
    }
}

std::string formatSemanticSummary(const SemanticResult& result) {
    std::ostringstream oss;
    printSemanticSummary(result, oss);
    return oss.str();
}

} // namespace rkcc::alias
