#include "ast/ast_printer.h"

#include <ostream>
#include <sstream>
#include <string>

namespace rkcc::alias {
namespace {

void appendRangeSuffix(std::ostream& os, const SourceRange& range, bool includeRanges) {
    if (!includeRanges) {
        return;
    }
    os << " [" << range.begin.line << ':' << range.begin.column
       << '-' << range.end.line << ':' << range.end.column << ']';
}

void writeIndent(std::ostream& os, std::size_t depth) {
    for (std::size_t i = 0; i < depth; ++i) {
        os << "  ";
    }
}

void printExpression(const ExpressionNode* expr,
                     std::ostream& os,
                     std::size_t depth,
                     bool includeRanges) {
    writeIndent(os, depth);
    if (expr == nullptr) {
        os << "<null-expression>\n";
        return;
    }

    switch (expr->kind()) {
        case AstNodeKind::IdentifierExpression: {
            const auto* id = static_cast<const IdentifierExpressionNode*>(expr);
            os << "IdentifierExpression(" << id->name() << ')';
            appendRangeSuffix(os, id->range(), includeRanges);
            os << '\n';
            break;
        }
        case AstNodeKind::IntegerLiteralExpression: {
            const auto* lit = static_cast<const IntegerLiteralExpressionNode*>(expr);
            os << "IntegerLiteralExpression(" << lit->lexeme() << ')';
            appendRangeSuffix(os, lit->range(), includeRanges);
            os << '\n';
            break;
        }
        case AstNodeKind::UnaryExpression: {
            const auto* un = static_cast<const UnaryExpressionNode*>(expr);
            os << "UnaryExpression(" << toString(un->op()) << ')';
            appendRangeSuffix(os, un->range(), includeRanges);
            os << '\n';
            printExpression(un->operand(), os, depth + 1, includeRanges);
            break;
        }
        case AstNodeKind::BinaryExpression: {
            const auto* bin = static_cast<const BinaryExpressionNode*>(expr);
            os << "BinaryExpression(" << toString(bin->op()) << ')';
            appendRangeSuffix(os, bin->range(), includeRanges);
            os << '\n';
            printExpression(bin->lhs(), os, depth + 1, includeRanges);
            printExpression(bin->rhs(), os, depth + 1, includeRanges);
            break;
        }
        default:
            os << "<unexpected-expression>\n";
            break;
    }
}

void printStatement(const StatementNode* stmt,
                    std::ostream& os,
                    std::size_t depth,
                    bool includeRanges) {
    writeIndent(os, depth);
    if (stmt == nullptr) {
        os << "<null-statement>\n";
        return;
    }

    switch (stmt->kind()) {
        case AstNodeKind::BlockStatement: {
            const auto* block = static_cast<const BlockStatementNode*>(stmt);
            os << "BlockStatement";
            appendRangeSuffix(os, block->range(), includeRanges);
            os << '\n';
            for (const auto& child : block->statements()) {
                printStatement(child.get(), os, depth + 1, includeRanges);
            }
            break;
        }
        case AstNodeKind::VariableDeclaration: {
            const auto* decl = static_cast<const VariableDeclarationNode*>(stmt);
            os << "VariableDeclaration(" << toString(decl->type()) << ' ' << decl->name() << ')';
            appendRangeSuffix(os, decl->range(), includeRanges);
            os << '\n';
            if (decl->hasInitializer()) {
                printExpression(decl->initializer(), os, depth + 1, includeRanges);
            }
            break;
        }
        case AstNodeKind::AssignmentStatement: {
            const auto* assign = static_cast<const AssignmentStatementNode*>(stmt);
            os << "AssignmentStatement";
            appendRangeSuffix(os, assign->range(), includeRanges);
            os << '\n';
            writeIndent(os, depth + 1);
            os << "Target:\n";
            printExpression(assign->target(), os, depth + 2, includeRanges);
            writeIndent(os, depth + 1);
            os << "Value:\n";
            printExpression(assign->value(), os, depth + 2, includeRanges);
            break;
        }
        case AstNodeKind::ReturnStatement: {
            const auto* ret = static_cast<const ReturnStatementNode*>(stmt);
            os << "ReturnStatement";
            appendRangeSuffix(os, ret->range(), includeRanges);
            os << '\n';
            printExpression(ret->value(), os, depth + 1, includeRanges);
            break;
        }
        default:
            os << "<unexpected-statement>\n";
            break;
    }
}

} // namespace

void printAst(const ProgramNode& program, std::ostream& os, bool includeRanges) {
    os << "Program";
    appendRangeSuffix(os, program.range(), includeRanges);
    os << '\n';
    for (const auto& fn : program.functions()) {
        writeIndent(os, 1);
        if (fn == nullptr) {
            os << "<null-function>\n";
            continue;
        }
        os << "FunctionDeclaration(" << toString(fn->returnType()) << ' ' << fn->name() << ')';
        appendRangeSuffix(os, fn->range(), includeRanges);
        os << '\n';
        printStatement(fn->body(), os, 2, includeRanges);
    }
}

std::string formatAst(const ProgramNode& program, bool includeRanges) {
    std::ostringstream oss;
    printAst(program, oss, includeRanges);
    return oss.str();
}

} // namespace rkcc::alias
