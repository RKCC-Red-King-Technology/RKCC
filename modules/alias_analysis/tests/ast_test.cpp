#include "ast/ast.h"
#include "ast/ast_printer.h"

#include <iostream>
#include <memory>
#include <string>
#include <utility>
#include <vector>

namespace {

int gFailures = 0;

void check(bool condition, const char* expr, int line) {
    if (!condition) {
        std::cerr << "FAIL line " << line << ": " << expr << '\n';
        ++gFailures;
    }
}

#define CHECK(cond) check((cond), #cond, __LINE__)

rkcc::alias::SourceRange span(std::size_t line, std::size_t colStart, std::size_t colEnd) {
    return rkcc::alias::SourceRange{
        {"ast.cpp", 0, line, colStart},
        {"ast.cpp", 0, line, colEnd}
    };
}

} // namespace

int main() {
    using namespace rkcc::alias;

    // AST-001..AST-018: Program, FunctionDeclaration, Statements, Expressions, Ranges, Ownership, Printer
    std::vector<std::unique_ptr<StatementNode>> stmts;

    // AST-004, AST-006: int a;
    const SyntacticType intType{BaseType::Int, 0, span(2, 5, 8)};
    stmts.push_back(std::make_unique<VariableDeclarationNode>(
        intType, "a", nullptr, span(2, 5, 11)));

    // AST-005, AST-007, AST-011, AST-013: int *p = &a;
    const SyntacticType ptrType{BaseType::Int, 1, span(3, 5, 10)};
    auto addrA = std::make_unique<UnaryExpressionNode>(
        UnaryOperator::AddressOf,
        std::make_unique<IdentifierExpressionNode>("a", span(3, 15, 16)),
        span(3, 14, 16));
    stmts.push_back(std::make_unique<VariableDeclarationNode>(
        ptrType, "p", std::move(addrA), span(3, 5, 17)));

    // AST-008, AST-009, AST-012, AST-014, AST-015: *p = 50 + 1;
    auto derefP = std::make_unique<UnaryExpressionNode>(
        UnaryOperator::Dereference,
        std::make_unique<IdentifierExpressionNode>("p", span(4, 6, 7)),
        span(4, 5, 7));
    auto sumExpr = std::make_unique<BinaryExpressionNode>(
        BinaryOperator::Add,
        std::make_unique<IntegerLiteralExpressionNode>("50", span(4, 10, 12)),
        std::make_unique<IntegerLiteralExpressionNode>("1", span(4, 15, 16)),
        span(4, 10, 16));
    stmts.push_back(std::make_unique<AssignmentStatementNode>(
        std::move(derefP), std::move(sumExpr), span(4, 5, 17)));

    // AST-010: return 0;
    stmts.push_back(std::make_unique<ReturnStatementNode>(
        std::make_unique<IntegerLiteralExpressionNode>("0", span(5, 12, 13)),
        span(5, 5, 14)));

    // AST-003: BlockStatement
    auto body = std::make_unique<BlockStatementNode>(std::move(stmts), span(1, 12, 1));
    CHECK(body->kind() == AstNodeKind::BlockStatement);
    CHECK(body->statements().size() == 4);

    // AST-002: FunctionDeclaration
    auto fn = std::make_unique<FunctionDeclarationNode>(
        intType, "main", std::move(body), span(1, 1, 1));
    CHECK(fn->kind() == AstNodeKind::FunctionDeclaration);
    CHECK(fn->name() == "main");
    CHECK(toString(fn->returnType()) == "int");

    // AST-001, AST-016, AST-018: Program & lifetime transfer
    std::vector<std::unique_ptr<FunctionDeclarationNode>> fns;
    fns.push_back(std::move(fn));
    auto program = std::make_unique<ProgramNode>(std::move(fns), span(1, 1, 1));
    std::unique_ptr<ProgramNode> movedProgram = std::move(program);
    CHECK(program == nullptr);
    CHECK(movedProgram != nullptr);
    CHECK(movedProgram->functions().size() == 1);

    const auto* mainFn = movedProgram->functions()[0].get();
    const auto& mainStmts = mainFn->body()->statements();

    const auto* declA = static_cast<const VariableDeclarationNode*>(mainStmts[0].get());
    CHECK(!declA->hasInitializer());
    CHECK(!declA->type().isPointer());
    CHECK(declA->range().begin.line == 2);

    const auto* declP = static_cast<const VariableDeclarationNode*>(mainStmts[1].get());
    CHECK(declP->hasInitializer());
    CHECK(declP->type().isPointer());
    CHECK(declP->type().pointerDepth == 1);
    CHECK(toString(declP->type()) == "int*");
    CHECK(declP->initializer()->kind() == AstNodeKind::UnaryExpression);
    const auto* initUnary = static_cast<const UnaryExpressionNode*>(declP->initializer());
    CHECK(initUnary->op() == UnaryOperator::AddressOf);
    CHECK(initUnary->operand()->kind() == AstNodeKind::IdentifierExpression);

    const auto* assign = static_cast<const AssignmentStatementNode*>(mainStmts[2].get());
    CHECK(assign->target()->kind() == AstNodeKind::UnaryExpression);
    CHECK(assign->value()->kind() == AstNodeKind::BinaryExpression);
    const auto* rhsBin = static_cast<const BinaryExpressionNode*>(assign->value());
    CHECK(rhsBin->op() == BinaryOperator::Add);
    CHECK(static_cast<const IntegerLiteralExpressionNode*>(rhsBin->lhs())->lexeme() == "50");
    CHECK(static_cast<const IntegerLiteralExpressionNode*>(rhsBin->rhs())->lexeme() == "1");

    // AST-017: Deterministic AST printing
    const std::string printed1 = formatAst(*movedProgram, false);
    const std::string printed2 = formatAst(*movedProgram, false);
    CHECK(printed1 == printed2);
    CHECK(printed1.find("FunctionDeclaration(int main)") != std::string::npos);
    CHECK(printed1.find("VariableDeclaration(int* p)") != std::string::npos);
    CHECK(printed1.find("UnaryExpression(Dereference)") != std::string::npos);
    CHECK(printed1.find("BinaryExpression(Add)") != std::string::npos);

    const std::string withRanges = formatAst(*movedProgram, true);
    CHECK(withRanges.find("[3:5-3:17]") != std::string::npos);

    if (gFailures != 0) {
        std::cerr << "ast_test: " << gFailures << " failure(s)\n";
        return 1;
    }
    std::cout << "ast_test: all checks passed (18 cases)\n";
    return 0;
}
