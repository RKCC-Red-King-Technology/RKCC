#include "ir/ir_generator.h"

#include "diagnostics/diagnostic_engine.h"
#include "ir/ir_validator.h"

#include <limits>
#include <utility>
#include <vector>

namespace rkcc::alias {
namespace {

IRBinaryOperator mapBinaryOperator(BinaryOperator op) noexcept {
    switch (op) {
        case BinaryOperator::Add:
            return IRBinaryOperator::Add;
        case BinaryOperator::Sub:
            return IRBinaryOperator::Sub;
        case BinaryOperator::Mul:
            return IRBinaryOperator::Mul;
        case BinaryOperator::Div:
            return IRBinaryOperator::Div;
        case BinaryOperator::Mod:
            return IRBinaryOperator::Mod;
    }
    return IRBinaryOperator::Add;
}

bool isIntMinUnaryLiteral(const UnaryExpressionNode& un,
                          const SemanticResult& sem) noexcept {
    if (un.op() != UnaryOperator::Minus || un.operand() == nullptr ||
        un.operand()->kind() != AstNodeKind::IntegerLiteralExpression) {
        return false;
    }
    const auto* lit = static_cast<const IntegerLiteralExpressionNode*>(un.operand());
    return !sem.integerValueFor(lit).has_value() && lit->lexeme() == "2147483648";
}

} // namespace

IRGenerator::IRGenerator(DiagnosticEngine& diagnostics) noexcept
    : diagnostics_(diagnostics) {}

void IRGenerator::reportIrError(const std::string& code,
                                const std::string& message,
                                const SourceRange& range) {
    diagnostics_.reportError(code, CompilerPhase::IR, message, range);
}

IRGenerationResult IRGenerator::generate(const ParseResult& parseResult,
                                         const SemanticResult& semanticResult) {
    if (!parseResult.success() || !semanticResult.success()) {
        return IRGenerationResult{nullptr, false};
    }
    return generate(*parseResult.program, semanticResult);
}

IRGenerationResult IRGenerator::generate(const ProgramNode& program,
                                         const SemanticResult& semanticResult) {
    if (!semanticResult.success() || diagnostics_.hasErrors()) {
        if (!semanticResult.success() && !diagnostics_.hasErrors()) {
            reportIrError("IR-001", "cannot generate IR from invalid SemanticResult", program.range());
        }
        return IRGenerationResult{nullptr, false};
    }

    auto irProgram = std::make_unique<IRProgram>();
    nextScopeId_ = 1;

    for (const auto& fn : program.functions()) {
        if (fn == nullptr) {
            continue;
        }
        IRBuilder builder(fn->name(), SemanticType::fromSyntacticType(fn->returnType()));
        std::vector<IRSymbolInfo> symbols;
        symbols.reserve(semanticResult.symbolTable.symbols().size());
        for (const auto& sym : semanticResult.symbolTable.symbols()) {
            if (sym != nullptr) {
                symbols.push_back(IRSymbolInfo{
                    sym->id,
                    sym->name,
                    sym->type,
                    sym->scopeId,
                    sym->declarationRange,
                    sym->hasInitializer
                });
            }
        }
        builder.setSymbols(std::move(symbols));

        if (!lowerFunction(*fn, semanticResult, builder)) {
            return IRGenerationResult{nullptr, false};
        }
        irProgram->functions.push_back(std::move(builder).build());
    }

    IRValidator validator(diagnostics_);
    if (!validator.validate(*irProgram)) {
        return IRGenerationResult{nullptr, false};
    }

    return IRGenerationResult{std::move(irProgram), true};
}

bool IRGenerator::lowerFunction(const FunctionDeclarationNode& fn,
                                const SemanticResult& sem,
                                IRBuilder& builder) {
    if (fn.body() == nullptr) {
        reportIrError("IR-008", "function body is null during IR lowering", fn.range());
        return false;
    }

    if (!lowerBlock(*fn.body(), sem, builder, /*isFunctionRootBlock=*/true)) {
        return false;
    }

    // Permit implicit `return 0;` in `main` when top-level body has no explicit return statement.
    bool hasTopLevelReturn = false;
    for (const auto& stmt : fn.body()->statements()) {
        if (stmt != nullptr && stmt->kind() == AstNodeKind::ReturnStatement) {
            hasTopLevelReturn = true;
            break;
        }
    }
    if (!hasTopLevelReturn) {
        builder.setCurrentScope(1);
        builder.emitReturn(IROperand::makeConstant(0), fn.body()->range());
    }

    return true;
}

bool IRGenerator::lowerBlock(const BlockStatementNode& block,
                             const SemanticResult& sem,
                             IRBuilder& builder,
                             bool isFunctionRootBlock) {
    const ScopeId blockScopeId = isFunctionRootBlock ? 1 : ++nextScopeId_;
    const ScopeId previousScope = builder.currentScope();
    builder.setCurrentScope(blockScopeId);
    builder.recordScopeEnter(blockScopeId, block.range());

    for (const auto& stmt : block.statements()) {
        if (stmt == nullptr) {
            continue;
        }
        if (!lowerStatement(*stmt, sem, builder)) {
            return false;
        }
    }

    builder.recordScopeExit(blockScopeId, block.range());
    builder.setCurrentScope(isFunctionRootBlock ? blockScopeId : previousScope);
    return true;
}

bool IRGenerator::lowerStatement(const StatementNode& stmt,
                                 const SemanticResult& sem,
                                 IRBuilder& builder) {
    switch (stmt.kind()) {
        case AstNodeKind::BlockStatement:
            return lowerBlock(
                static_cast<const BlockStatementNode&>(stmt),
                sem,
                builder,
                /*isFunctionRootBlock=*/false);
        case AstNodeKind::VariableDeclaration:
            return lowerVariableDeclaration(
                static_cast<const VariableDeclarationNode&>(stmt), sem, builder);
        case AstNodeKind::AssignmentStatement:
            return lowerAssignment(
                static_cast<const AssignmentStatementNode&>(stmt), sem, builder);
        case AstNodeKind::ReturnStatement:
            return lowerReturn(
                static_cast<const ReturnStatementNode&>(stmt), sem, builder);
        default:
            reportIrError("IR-004", "unsupported AST statement node during IR lowering", stmt.range());
            return false;
    }
}

bool IRGenerator::lowerVariableDeclaration(const VariableDeclarationNode& decl,
                                           const SemanticResult& sem,
                                           IRBuilder& builder) {
    const SymbolId symId = sem.symbolForDeclaration(&decl);
    const Symbol* sym = sem.symbolTable.findById(symId);
    if (symId == kInvalidSymbolId || sym == nullptr) {
        reportIrError("IR-002",
                      "missing resolved SymbolId for declaration '" + decl.name() + "'",
                      decl.range());
        return false;
    }

    builder.recordVariableDeclared(symId, sym->scopeId, decl.range());
    if (!decl.hasInitializer()) {
        return true;
    }

    const IROperand dest = IROperand::makeSymbol(symId, sym->type);
    return lowerExpressionInto(*decl.initializer(), dest, decl.range(), sem, builder);
}

bool IRGenerator::lowerAssignment(const AssignmentStatementNode& assign,
                                  const SemanticResult& sem,
                                  IRBuilder& builder) {
    if (assign.target() == nullptr || assign.value() == nullptr) {
        reportIrError("IR-008", "malformed AssignmentStatementNode", assign.range());
        return false;
    }

    if (assign.target()->kind() == AstNodeKind::IdentifierExpression) {
        const auto& targetIdNode = static_cast<const IdentifierExpressionNode&>(*assign.target());
        const SymbolId symId = sem.symbolForIdentifier(&targetIdNode);
        const Symbol* sym = sem.symbolTable.findById(symId);
        if (symId == kInvalidSymbolId || sym == nullptr) {
            reportIrError("IR-002",
                          "missing resolved SymbolId for assignment target '" +
                              targetIdNode.name() + "'",
                          targetIdNode.range());
            return false;
        }
        const IROperand dest = IROperand::makeSymbol(symId, sym->type);
        return lowerExpressionInto(*assign.value(), dest, assign.range(), sem, builder);
    }

    if (assign.target()->kind() == AstNodeKind::UnaryExpression) {
        const auto& targetUn = static_cast<const UnaryExpressionNode&>(*assign.target());
        if (targetUn.op() == UnaryOperator::Dereference && targetUn.operand() != nullptr) {
            bool ok = true;
            const IROperand ptrOp = lowerRValue(*targetUn.operand(), sem, builder, ok);
            if (!ok) {
                return false;
            }
            const IROperand valOp = lowerRValue(*assign.value(), sem, builder, ok);
            if (!ok) {
                return false;
            }
            builder.emitStore(ptrOp, valOp, assign.range());
            return true;
        }
    }

    reportIrError("IR-004", "unsupported assignment target during IR lowering", assign.range());
    return false;
}

bool IRGenerator::lowerReturn(const ReturnStatementNode& ret,
                              const SemanticResult& sem,
                              IRBuilder& builder) {
    if (ret.value() == nullptr) {
        reportIrError("IR-008", "ReturnStatementNode missing value", ret.range());
        return false;
    }

    bool ok = true;
    const IROperand valOp = lowerRValue(*ret.value(), sem, builder, ok);
    if (!ok) {
        return false;
    }
    builder.emitReturn(valOp, ret.range());
    return true;
}

bool IRGenerator::lowerExpressionInto(const ExpressionNode& expr,
                                        const IROperand& destination,
                                        const SourceRange& statementRange,
                                        const SemanticResult& sem,
                                        IRBuilder& builder) {
    if (expr.kind() == AstNodeKind::IntegerLiteralExpression) {
        const auto& lit = static_cast<const IntegerLiteralExpressionNode&>(expr);
        const auto val = sem.integerValueFor(&lit);
        if (!val.has_value()) {
            reportIrError("IR-003", "missing validated integer value for literal", lit.range());
            return false;
        }
        builder.emitAssign(destination, *val, statementRange);
        return true;
    }

    if (expr.kind() == AstNodeKind::UnaryExpression) {
        const auto& un = static_cast<const UnaryExpressionNode&>(expr);
        if (isIntMinUnaryLiteral(un, sem)) {
            builder.emitAssign(
                destination, std::numeric_limits<std::int32_t>::min(), statementRange);
            return true;
        }
        if (un.op() == UnaryOperator::AddressOf && un.operand() != nullptr &&
            un.operand()->kind() == AstNodeKind::IdentifierExpression) {
            const auto& targetIdNode = static_cast<const IdentifierExpressionNode&>(*un.operand());
            const SymbolId targetSymId = sem.symbolForIdentifier(&targetIdNode);
            const Symbol* targetSym = sem.symbolTable.findById(targetSymId);
            if (targetSymId == kInvalidSymbolId || targetSym == nullptr) {
                reportIrError("IR-002",
                              "missing resolved SymbolId for address-of target '" +
                                  targetIdNode.name() + "'",
                              targetIdNode.range());
                return false;
            }
            builder.emitAddressOf(
                destination, IRSymbolRef{targetSymId, targetSym->type}, statementRange);
            return true;
        }
    }

    bool ok = true;
    const IROperand rhs = lowerRValue(expr, sem, builder, ok);
    if (!ok) {
        return false;
    }
    builder.emitCopy(destination, rhs, statementRange);
    return true;
}

IROperand IRGenerator::lowerRValue(const ExpressionNode& expr,
                                   const SemanticResult& sem,
                                   IRBuilder& builder,
                                   bool& ok) {
    switch (expr.kind()) {
        case AstNodeKind::IdentifierExpression: {
            const auto& id = static_cast<const IdentifierExpressionNode&>(expr);
            const SymbolId symId = sem.symbolForIdentifier(&id);
            const Symbol* sym = sem.symbolTable.findById(symId);
            if (symId == kInvalidSymbolId || sym == nullptr) {
                reportIrError("IR-002",
                              "missing resolved SymbolId for identifier '" + id.name() + "'",
                              id.range());
                ok = false;
                return IROperand{};
            }
            return IROperand::makeSymbol(symId, sym->type);
        }
        case AstNodeKind::IntegerLiteralExpression: {
            const auto& lit = static_cast<const IntegerLiteralExpressionNode&>(expr);
            const auto val = sem.integerValueFor(&lit);
            if (!val.has_value()) {
                reportIrError("IR-003", "missing validated integer value for literal", lit.range());
                ok = false;
                return IROperand{};
            }
            return IROperand::makeConstant(*val);
        }
        case AstNodeKind::UnaryExpression:
            return lowerUnaryRValue(
                static_cast<const UnaryExpressionNode&>(expr), sem, builder, ok);
        case AstNodeKind::BinaryExpression:
            return lowerBinaryRValue(
                static_cast<const BinaryExpressionNode&>(expr), sem, builder, ok);
        default:
            reportIrError("IR-004", "unsupported AST expression node during IR lowering", expr.range());
            ok = false;
            return IROperand{};
    }
}

IROperand IRGenerator::lowerUnaryRValue(const UnaryExpressionNode& un,
                                        const SemanticResult& sem,
                                        IRBuilder& builder,
                                        bool& ok) {
    if (un.operand() == nullptr) {
        reportIrError("IR-008", "UnaryExpressionNode missing operand", un.range());
        ok = false;
        return IROperand{};
    }

    if (isIntMinUnaryLiteral(un, sem)) {
        return IROperand::makeConstant(std::numeric_limits<std::int32_t>::min());
    }

    const ExpressionMetadata* meta = sem.metadataFor(&un);
    if (meta == nullptr || !meta->type.isValid()) {
        reportIrError("IR-003", "missing semantic type metadata for unary expression", un.range());
        ok = false;
        return IROperand{};
    }

    switch (un.op()) {
        case UnaryOperator::AddressOf: {
            if (un.operand()->kind() != AstNodeKind::IdentifierExpression) {
                reportIrError("IR-004", "AddressOf operand must be an identifier", un.range());
                ok = false;
                return IROperand{};
            }
            const auto& targetIdNode = static_cast<const IdentifierExpressionNode&>(*un.operand());
            const SymbolId targetSymId = sem.symbolForIdentifier(&targetIdNode);
            const Symbol* targetSym = sem.symbolTable.findById(targetSymId);
            if (targetSymId == kInvalidSymbolId || targetSym == nullptr) {
                reportIrError("IR-002", "missing SymbolId for AddressOf operand", un.range());
                ok = false;
                return IROperand{};
            }
            const IROperand temp = builder.createTemporary(meta->type, un.range());
            builder.emitAddressOf(temp, IRSymbolRef{targetSymId, targetSym->type}, un.range());
            return temp;
        }
        case UnaryOperator::Dereference: {
            const IROperand ptrOp = lowerRValue(*un.operand(), sem, builder, ok);
            if (!ok) {
                return IROperand{};
            }
            const IROperand temp = builder.createTemporary(meta->type, un.range());
            builder.emitLoad(temp, ptrOp, un.range());
            return temp;
        }
        case UnaryOperator::Plus:
        case UnaryOperator::Minus: {
            const IROperand operandOp = lowerRValue(*un.operand(), sem, builder, ok);
            if (!ok) {
                return IROperand{};
            }
            const IRUnaryOperator irOp = (un.op() == UnaryOperator::Plus)
                ? IRUnaryOperator::Plus
                : IRUnaryOperator::Minus;
            const IROperand temp = builder.createTemporary(meta->type, un.range());
            builder.emitUnaryOp(temp, irOp, operandOp, un.range());
            return temp;
        }
    }

    ok = false;
    return IROperand{};
}

IROperand IRGenerator::lowerBinaryRValue(const BinaryExpressionNode& bin,
                                         const SemanticResult& sem,
                                         IRBuilder& builder,
                                         bool& ok) {
    // Lower left-associative binary spines iteratively to avoid deep recursion on long chains.
    std::vector<const BinaryExpressionNode*> spine;
    const ExpressionNode* cursor = &bin;
    while (cursor != nullptr && cursor->kind() == AstNodeKind::BinaryExpression) {
        const auto* node = static_cast<const BinaryExpressionNode*>(cursor);
        spine.push_back(node);
        cursor = node->lhs();
    }

    if (cursor == nullptr) {
        reportIrError("IR-008", "BinaryExpressionNode missing lhs operand", bin.range());
        ok = false;
        return IROperand{};
    }

    IROperand lhsOp = lowerRValue(*cursor, sem, builder, ok);
    if (!ok) {
        return IROperand{};
    }

    for (auto it = spine.rbegin(); it != spine.rend(); ++it) {
        const BinaryExpressionNode* node = *it;
        if (node->rhs() == nullptr) {
            reportIrError("IR-008", "BinaryExpressionNode missing rhs operand", node->range());
            ok = false;
            return IROperand{};
        }
        const IROperand rhsOp = lowerRValue(*node->rhs(), sem, builder, ok);
        if (!ok) {
            return IROperand{};
        }
        const ExpressionMetadata* meta = sem.metadataFor(node);
        if (meta == nullptr || !meta->type.isValid()) {
            reportIrError("IR-003", "missing semantic type metadata for binary expression",
                          node->range());
            ok = false;
            return IROperand{};
        }
        const IROperand temp = builder.createTemporary(meta->type, node->range());
        builder.emitBinaryOp(temp, mapBinaryOperator(node->op()), lhsOp, rhsOp, node->range());
        lhsOp = temp;
    }

    return lhsOp;
}

} // namespace rkcc::alias
