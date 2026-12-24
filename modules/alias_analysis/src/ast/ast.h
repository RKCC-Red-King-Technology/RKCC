#pragma once

#include "source/source_location.h"

#include <cstdint>
#include <memory>
#include <string>
#include <vector>

namespace rkcc::alias {

enum class AstNodeKind {
    Program,
    FunctionDeclaration,
    BlockStatement,
    VariableDeclaration,
    AssignmentStatement,
    ReturnStatement,
    IdentifierExpression,
    IntegerLiteralExpression,
    UnaryExpression,
    BinaryExpression
};

enum class BaseType {
    Int
};

/**
 * @brief Syntactic type descriptor for Tier-1 declarations (int and int*).
 */
struct SyntacticType {
    BaseType baseType = BaseType::Int;
    std::uint8_t pointerDepth = 0;
    SourceRange range;

    bool isPointer() const noexcept { return pointerDepth > 0; }

    bool operator==(const SyntacticType& other) const noexcept {
        return baseType == other.baseType && pointerDepth == other.pointerDepth;
    }

    bool operator!=(const SyntacticType& other) const noexcept {
        return !(*this == other);
    }
};

enum class UnaryOperator {
    Plus,
    Minus,
    Dereference,
    AddressOf
};

enum class BinaryOperator {
    Add,
    Sub,
    Mul,
    Div,
    Mod
};

/**
 * @brief Base class for all Abstract Syntax Tree nodes.
 */
class AstNode {
public:
    explicit AstNode(AstNodeKind kind, SourceRange range) noexcept
        : kind_(kind), range_(std::move(range)) {}
    virtual ~AstNode() = default;

    AstNode(const AstNode&) = delete;
    AstNode& operator=(const AstNode&) = delete;
    AstNode(AstNode&&) noexcept = default;
    AstNode& operator=(AstNode&&) noexcept = default;

    AstNodeKind kind() const noexcept { return kind_; }
    const SourceRange& range() const noexcept { return range_; }
    void setRange(SourceRange range) noexcept { range_ = std::move(range); }

private:
    AstNodeKind kind_;
    SourceRange range_;
};

class ExpressionNode : public AstNode {
public:
    using AstNode::AstNode;
};

class StatementNode : public AstNode {
public:
    using AstNode::AstNode;
};

class IdentifierExpressionNode final : public ExpressionNode {
public:
    IdentifierExpressionNode(std::string name, SourceRange range)
        : ExpressionNode(AstNodeKind::IdentifierExpression, std::move(range)),
          name_(std::move(name)) {}

    const std::string& name() const noexcept { return name_; }

private:
    std::string name_;
};

class IntegerLiteralExpressionNode final : public ExpressionNode {
public:
    IntegerLiteralExpressionNode(std::string lexeme, SourceRange range)
        : ExpressionNode(AstNodeKind::IntegerLiteralExpression, std::move(range)),
          lexeme_(std::move(lexeme)) {}

    const std::string& lexeme() const noexcept { return lexeme_; }

private:
    std::string lexeme_;
};

class UnaryExpressionNode final : public ExpressionNode {
public:
    UnaryExpressionNode(UnaryOperator op,
                        std::unique_ptr<ExpressionNode> operand,
                        SourceRange range)
        : ExpressionNode(AstNodeKind::UnaryExpression, std::move(range)),
          op_(op),
          operand_(std::move(operand)) {}

    UnaryOperator op() const noexcept { return op_; }
    const ExpressionNode* operand() const noexcept { return operand_.get(); }

private:
    UnaryOperator op_;
    std::unique_ptr<ExpressionNode> operand_;
};

class BinaryExpressionNode final : public ExpressionNode {
public:
    BinaryExpressionNode(BinaryOperator op,
                         std::unique_ptr<ExpressionNode> lhs,
                         std::unique_ptr<ExpressionNode> rhs,
                         SourceRange range)
        : ExpressionNode(AstNodeKind::BinaryExpression, std::move(range)),
          op_(op),
          lhs_(std::move(lhs)),
          rhs_(std::move(rhs)) {}

    BinaryOperator op() const noexcept { return op_; }
    const ExpressionNode* lhs() const noexcept { return lhs_.get(); }
    const ExpressionNode* rhs() const noexcept { return rhs_.get(); }

private:
    BinaryOperator op_;
    std::unique_ptr<ExpressionNode> lhs_;
    std::unique_ptr<ExpressionNode> rhs_;
};

class BlockStatementNode final : public StatementNode {
public:
    BlockStatementNode(std::vector<std::unique_ptr<StatementNode>> statements,
                       SourceRange range)
        : StatementNode(AstNodeKind::BlockStatement, std::move(range)),
          statements_(std::move(statements)) {}

    const std::vector<std::unique_ptr<StatementNode>>& statements() const noexcept {
        return statements_;
    }

private:
    std::vector<std::unique_ptr<StatementNode>> statements_;
};

class VariableDeclarationNode final : public StatementNode {
public:
    VariableDeclarationNode(SyntacticType type,
                            std::string name,
                            std::unique_ptr<ExpressionNode> initializer,
                            SourceRange range)
        : StatementNode(AstNodeKind::VariableDeclaration, std::move(range)),
          type_(std::move(type)),
          name_(std::move(name)),
          initializer_(std::move(initializer)) {}

    const SyntacticType& type() const noexcept { return type_; }
    const std::string& name() const noexcept { return name_; }
    const ExpressionNode* initializer() const noexcept { return initializer_.get(); }
    bool hasInitializer() const noexcept { return initializer_ != nullptr; }

private:
    SyntacticType type_;
    std::string name_;
    std::unique_ptr<ExpressionNode> initializer_;
};

class AssignmentStatementNode final : public StatementNode {
public:
    AssignmentStatementNode(std::unique_ptr<ExpressionNode> target,
                            std::unique_ptr<ExpressionNode> value,
                            SourceRange range)
        : StatementNode(AstNodeKind::AssignmentStatement, std::move(range)),
          target_(std::move(target)),
          value_(std::move(value)) {}

    const ExpressionNode* target() const noexcept { return target_.get(); }
    const ExpressionNode* value() const noexcept { return value_.get(); }

private:
    std::unique_ptr<ExpressionNode> target_;
    std::unique_ptr<ExpressionNode> value_;
};

class ReturnStatementNode final : public StatementNode {
public:
    ReturnStatementNode(std::unique_ptr<ExpressionNode> value, SourceRange range)
        : StatementNode(AstNodeKind::ReturnStatement, std::move(range)),
          value_(std::move(value)) {}

    const ExpressionNode* value() const noexcept { return value_.get(); }

private:
    std::unique_ptr<ExpressionNode> value_;
};

class FunctionDeclarationNode final : public AstNode {
public:
    FunctionDeclarationNode(SyntacticType returnType,
                            std::string name,
                            std::unique_ptr<BlockStatementNode> body,
                            SourceRange range)
        : AstNode(AstNodeKind::FunctionDeclaration, std::move(range)),
          returnType_(std::move(returnType)),
          name_(std::move(name)),
          body_(std::move(body)) {}

    const SyntacticType& returnType() const noexcept { return returnType_; }
    const std::string& name() const noexcept { return name_; }
    const BlockStatementNode* body() const noexcept { return body_.get(); }

private:
    SyntacticType returnType_;
    std::string name_;
    std::unique_ptr<BlockStatementNode> body_;
};

class ProgramNode final : public AstNode {
public:
    ProgramNode(std::vector<std::unique_ptr<FunctionDeclarationNode>> functions,
                SourceRange range)
        : AstNode(AstNodeKind::Program, std::move(range)),
          functions_(std::move(functions)) {}

    const std::vector<std::unique_ptr<FunctionDeclarationNode>>& functions() const noexcept {
        return functions_;
    }

private:
    std::vector<std::unique_ptr<FunctionDeclarationNode>> functions_;
};

std::string toString(AstNodeKind kind);
std::string toString(const SyntacticType& type);
std::string toString(UnaryOperator op);
std::string toString(BinaryOperator op);

} // namespace rkcc::alias
