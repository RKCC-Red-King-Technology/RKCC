package rkcc.compiler.parser;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import rkcc.compiler.ast.AssignmentNode;
import rkcc.compiler.ast.AstNode;
import rkcc.compiler.ast.BinaryExpressionNode;
import rkcc.compiler.ast.BooleanLiteralNode;
import rkcc.compiler.ast.BlockStatementNode;
import rkcc.compiler.ast.BreakStatementNode;
import rkcc.compiler.ast.ContinueStatementNode;
import rkcc.compiler.ast.ExpressionStatementNode;
import rkcc.compiler.ast.ForStatementNode;
import rkcc.compiler.ast.CastExpressionNode;
import rkcc.compiler.ast.CharacterLiteralNode;
import rkcc.compiler.ast.CompilationUnit;
import rkcc.compiler.ast.Expression;
import rkcc.compiler.ast.FloatingPointLiteralNode;
import rkcc.compiler.ast.IntegerLiteralNode;
import rkcc.compiler.ast.IfStatementNode;
import rkcc.compiler.ast.Statement;
import rkcc.compiler.ast.UnaryExpressionNode;
import rkcc.compiler.ast.UpdateExpressionNode;
import rkcc.compiler.ast.VariableDeclarationNode;
import rkcc.compiler.ast.VariableReferenceNode;
import rkcc.compiler.ast.WhileStatementNode;
import rkcc.compiler.core.AbstractTypeParser;
import rkcc.compiler.core.TypeRegistry;
import rkcc.compiler.diagnostics.CompilerException;
import rkcc.compiler.diagnostics.Diagnostic;
import rkcc.compiler.diagnostics.DiagnosticCode;
import rkcc.compiler.diagnostics.DiagnosticCollector;
import rkcc.compiler.diagnostics.SourceLocation;
import rkcc.compiler.diagnostics.SourceSpan;
import rkcc.compiler.lexer.Token;
import rkcc.compiler.lexer.TokenStream;
import rkcc.compiler.lexer.TokenType;
import rkcc.compiler.types.TypeDescriptor;

/**
 * Recursive-descent parser for integral variable declarations, assignments, and expressions.
 *
 * <p>Uses {@link TypeRegistry} and registered {@link AbstractTypeParser} implementations
 * to recognize supported declaration types while preserving full backward compatibility
 * with the default integral-language subset.</p>
 */
public final class Parser {

    private final TypeRegistry typeRegistry;

    /**
     * Creates a parser configured with the default {@link IntegralTypeParser} registered
     * in a fresh {@link TypeRegistry}.
     */
    public Parser() {
        this(defaultIntegralRegistry());
    }

    /**
     * Creates a parser backed by the supplied {@link TypeRegistry}.
     *
     * @param typeRegistry non-null type registry providing declaration type parsers
     */
    public Parser(TypeRegistry typeRegistry) {
        if (typeRegistry == null) {
            throw new IllegalArgumentException("typeRegistry must not be null");
        }
        this.typeRegistry = typeRegistry;
    }

    private static TypeRegistry defaultIntegralRegistry() {
        TypeRegistry registry = new TypeRegistry();
        registry.register(new IntegralTypeParser());
        registry.register(new FloatingPointTypeParser());
        registry.register(new BooleanTypeParser());
        return registry;
    }

    /**
     * Parses statements through EOF.
     *
     * @param tokens EOF-terminated token stream
     * @param diagnostics collector that receives a syntax diagnostic before an error is thrown
     * @return the parsed compilation unit
     * @throws IllegalArgumentException if either argument is null
     * @throws CompilerException if the stream contains invalid syntax
     */
    public CompilationUnit parse(TokenStream tokens, DiagnosticCollector diagnostics) {
        if (tokens == null) {
            throw new IllegalArgumentException("tokens must not be null");
        }
        if (diagnostics == null) {
            throw new IllegalArgumentException("diagnostics must not be null");
        }
        return new ParseSession(tokens, diagnostics, typeRegistry).parseCompilationUnit();
    }

    private static final int MAX_EXPRESSION_DEPTH = 256;

    private static final class ParseSession {
        private final TokenStream tokens;
        private final DiagnosticCollector diagnostics;
        private final TypeRegistry typeRegistry;
        private int expressionDepth = 0;

        private ParseSession(
                TokenStream tokens,
                DiagnosticCollector diagnostics,
                TypeRegistry typeRegistry) {
            this.tokens = tokens;
            this.diagnostics = diagnostics;
            this.typeRegistry = typeRegistry;
        }

        private CompilationUnit parseCompilationUnit() {
            List<Statement> statements = new ArrayList<>();
            SourceLocation start = tokens.peek().location();
            while (!tokens.isAtEnd()) {
                statements.add(parseStatement());
            }
            if (!statements.isEmpty()) {
                start = statements.get(0).location().orElse(start);
            }
            return new CompilationUnit(statements, start);
        }

        private Statement parseStatement() {
            if (tokens.check(TokenType.IF)) {
                return parseIfStatement();
            }
            if (tokens.check(TokenType.WHILE)) {
                return parseWhileStatement();
            }
            if (tokens.check(TokenType.FOR)) {
                return parseForStatement();
            }
            if (tokens.check(TokenType.BREAK)) {
                Token breakToken = tokens.advance();
                expect(TokenType.SEMICOLON, "Expected ';' after break");
                return new BreakStatementNode(breakToken.location());
            }
            if (tokens.check(TokenType.CONTINUE)) {
                Token continueToken = tokens.advance();
                expect(TokenType.SEMICOLON, "Expected ';' after continue");
                return new ContinueStatementNode(continueToken.location());
            }
            if (tokens.check(TokenType.LEFT_BRACE)) {
                return parseBlockStatement();
            }
            Optional<AbstractTypeParser<?>> typeParser = typeRegistry.resolve(tokens.peek());
            if (typeParser.isPresent() && typeParser.get().supports(tokens)) {
                return parseVariableDeclaration(typeParser.get());
            }
            if (tokens.check(TokenType.IDENTIFIER) && tokens.peek(1).is(TokenType.ASSIGN)) {
                return parseAssignment();
            }
            if (tokens.check(TokenType.INCREMENT) || tokens.check(TokenType.DECREMENT)) {
                Token update = tokens.peek();
                Expression expression = parseExpression();
                expect(TokenType.SEMICOLON, "Expected ';' after update expression");
                return new ExpressionStatementNode(expression, update.location());
            }
            if (tokens.check(TokenType.IDENTIFIER)
                    && (tokens.peek(1).is(TokenType.INCREMENT)
                    || tokens.peek(1).is(TokenType.DECREMENT))) {
                Token identifier = tokens.peek();
                Expression expression = parseExpression();
                expect(TokenType.SEMICOLON, "Expected ';' after update expression");
                return new ExpressionStatementNode(expression, identifier.location());
            }
            throw syntaxError(
                    DiagnosticCode.SYN_UNEXPECTED_TOKEN,
                    "Expected a supported statement, but found "
                            + describe(tokens.peek()),
                    tokens.peek().location());
        }

        private IfStatementNode parseIfStatement() {
            Token ifToken = tokens.advance();
            expect(TokenType.LEFT_PAREN, "Expected '(' after 'if'");
            Expression condition = parseExpression();
            expect(TokenType.RIGHT_PAREN, "Expected ')' after if condition");
            Statement thenBranch = parseControlBranch();
            Optional<Statement> elseBranch = tokens.match(TokenType.ELSE)
                    ? Optional.of(parseControlBranch())
                    : Optional.empty();
            return new IfStatementNode(condition, thenBranch, elseBranch, ifToken.location());
        }

        private Statement parseControlBranch() {
            Statement branch = parseStatement();
            if (branch instanceof VariableDeclarationNode) {
                throw syntaxError(
                        DiagnosticCode.SYN_UNEXPECTED_TOKEN,
                        "A local variable declaration in a control-flow branch must be enclosed in a block",
                        branch.location().orElse(tokens.peek().location()));
            }
            return branch;
        }

        private WhileStatementNode parseWhileStatement() {
            Token whileToken = tokens.advance();
            expect(TokenType.LEFT_PAREN, "Expected '(' after 'while'");
            Expression condition = parseExpression();
            expect(TokenType.RIGHT_PAREN, "Expected ')' after while condition");
            return new WhileStatementNode(condition, parseControlBranch(), whileToken.location());
        }

        private ForStatementNode parseForStatement() {
            Token forToken = tokens.advance();
            expect(TokenType.LEFT_PAREN, "Expected '(' after 'for'");

            Optional<Statement> initializer = Optional.empty();
            if (!tokens.check(TokenType.SEMICOLON)) {
                Optional<AbstractTypeParser<?>> initTypeParser = typeRegistry.resolve(tokens.peek());
                if (initTypeParser.isPresent() && initTypeParser.get().supports(tokens)) {
                    initializer = Optional.of(parseVariableDeclaration(initTypeParser.get(), false));
                } else if (tokens.check(TokenType.IDENTIFIER) && tokens.peek(1).is(TokenType.ASSIGN)) {
                    initializer = Optional.of(parseAssignment(false));
                } else {
                    throw syntaxError(
                            DiagnosticCode.SYN_UNEXPECTED_TOKEN,
                            "Expected a declaration or assignment in for initializer",
                            tokens.peek().location());
                }
            }
            expect(TokenType.SEMICOLON, "Expected ';' after for initializer");

            Optional<Expression> condition = tokens.check(TokenType.SEMICOLON)
                    ? Optional.empty()
                    : Optional.of(parseExpression());
            expect(TokenType.SEMICOLON, "Expected ';' after for condition");

            Optional<AssignmentNode> update = Optional.empty();
            if (!tokens.check(TokenType.RIGHT_PAREN)) {
                if ((tokens.check(TokenType.INCREMENT) || tokens.check(TokenType.DECREMENT))) {
                    Token operator = tokens.advance();
                    Token identifier = expect(
                            TokenType.IDENTIFIER,
                            "Expected a variable name after '" + operator.lexeme() + "'");
                    update = Optional.of(new AssignmentNode(
                            identifier.lexeme(),
                            new BinaryExpressionNode(
                                    new VariableReferenceNode(identifier.lexeme(), identifier.location()),
                                    operator.type() == TokenType.INCREMENT
                                            ? new Token(TokenType.PLUS, "+", operator.location())
                                            : new Token(TokenType.MINUS, "-", operator.location()),
                                    new IntegerLiteralNode("1", operator.location()),
                                    identifier.location()),
                            identifier.location()));
                } else if (tokens.check(TokenType.IDENTIFIER)
                        && (tokens.peek(1).is(TokenType.INCREMENT)
                        || tokens.peek(1).is(TokenType.DECREMENT))) {
                    Token identifier = tokens.advance();
                    Token operator = tokens.advance();
                    update = Optional.of(new AssignmentNode(
                            identifier.lexeme(),
                            new BinaryExpressionNode(
                                    new VariableReferenceNode(identifier.lexeme(), identifier.location()),
                                    operator.type() == TokenType.INCREMENT
                                            ? new Token(TokenType.PLUS, "+", operator.location())
                                            : new Token(TokenType.MINUS, "-", operator.location()),
                                    new IntegerLiteralNode(
                                            "1",
                                            operator.location()),
                                    identifier.location()),
                            identifier.location()));
                } else if (!tokens.check(TokenType.IDENTIFIER) || !tokens.peek(1).is(TokenType.ASSIGN)) {
                    throw syntaxError(
                            DiagnosticCode.SYN_UNEXPECTED_TOKEN,
                            "Expected an assignment or increment/decrement update",
                            tokens.peek().location());
                } else {
                    update = Optional.of(parseAssignment(false));
                }
            }
            expect(TokenType.RIGHT_PAREN, "Expected ')' after for clauses");
            return new ForStatementNode(initializer, condition, update,
                    parseControlBranch(), forToken.location());
        }

        private BlockStatementNode parseBlockStatement() {
            Token openBrace = expect(TokenType.LEFT_BRACE, "Expected '{' to begin block");
            List<Statement> statements = new ArrayList<>();
            while (!tokens.check(TokenType.RIGHT_BRACE) && !tokens.isAtEnd()) {
                statements.add(parseStatement());
            }
            expect(
                    TokenType.RIGHT_BRACE,
                    DiagnosticCode.SYN_EXPECTED_TOKEN_MISSING,
                    "Expected '}' to close block");
            return new BlockStatementNode(statements, openBrace.location());
        }

        private VariableDeclarationNode parseVariableDeclaration(AbstractTypeParser<?> typeParser) {
            return parseVariableDeclaration(typeParser, true);
        }

        private VariableDeclarationNode parseVariableDeclaration(
                AbstractTypeParser<?> typeParser, boolean consumeSemicolon) {
            Token typeToken = tokens.peek();
            AstNode parsedType = typeParser.parse(tokens);
            String typeName = parsedType.typeDescriptor()
                    .map(TypeDescriptor::typeName)
                    .orElse(typeToken.lexeme());
            SourceLocation typeLocation = parsedType.location().orElse(typeToken.location());

            Token name = expect(TokenType.IDENTIFIER, "Expected a variable name after '" + typeName + "'");
            var initializer = tokens.match(TokenType.ASSIGN)
                    ? Optional.of(parseExpression())
                    : Optional.<Expression>empty();
            if (consumeSemicolon) {
                expect(
                        TokenType.SEMICOLON,
                        DiagnosticCode.SYN_EXPECTED_TOKEN_MISSING,
                        "Expected ';' after variable declaration");
            }
            return new VariableDeclarationNode(typeName, name.lexeme(), initializer, typeLocation);
        }

        private AssignmentNode parseAssignment() {
            return parseAssignment(true);
        }

        private AssignmentNode parseAssignment(boolean consumeSemicolon) {
            Token name = tokens.advance();
            expect(TokenType.ASSIGN, DiagnosticCode.SYN_UNEXPECTED_TOKEN, "Expected '=' after assignment target");
            Expression value = parseExpression();
            if (consumeSemicolon) {
                expect(TokenType.SEMICOLON, DiagnosticCode.SYN_EXPECTED_TOKEN_MISSING,
                        "Expected ';' after assignment");
            }
            return new AssignmentNode(name.lexeme(), value, name.location());
        }

        private Expression parseExpression() {
            return parseLogicalOr();
        }

        private Expression parseLogicalOr() {
            Expression expression = parseLogicalAnd();
            while (tokens.check(TokenType.LOGICAL_OR)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseLogicalAnd());
            }
            return expression;
        }

        private Expression parseLogicalAnd() {
            Expression expression = parseBitwiseOr();
            while (tokens.check(TokenType.LOGICAL_AND)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseBitwiseOr());
            }
            return expression;
        }

        private Expression parseBitwiseOr() {
            Expression expression = parseBitwiseXor();
            while (tokens.check(TokenType.BITWISE_OR)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseBitwiseXor());
            }
            return expression;
        }

        private Expression parseBitwiseXor() {
            Expression expression = parseBitwiseAnd();
            while (tokens.check(TokenType.BITWISE_XOR)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseBitwiseAnd());
            }
            return expression;
        }

        private Expression parseBitwiseAnd() {
            Expression expression = parseEquality();
            while (tokens.check(TokenType.BITWISE_AND)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseEquality());
            }
            return expression;
        }

        private Expression parseEquality() {
            Expression expression = parseRelational();
            while (tokens.check(TokenType.EQUAL_EQUAL) || tokens.check(TokenType.NOT_EQUAL)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseRelational());
            }
            return expression;
        }

        private Expression parseRelational() {
            Expression expression = parseShift();
            while (tokens.check(TokenType.LESS_THAN)
                    || tokens.check(TokenType.GREATER_THAN)
                    || tokens.check(TokenType.LESS_THAN_OR_EQUAL)
                    || tokens.check(TokenType.GREATER_THAN_OR_EQUAL)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseShift());
            }
            return expression;
        }

        private Expression parseShift() {
            Expression expression = parseAdditive();
            while (tokens.check(TokenType.LEFT_SHIFT)
                    || tokens.check(TokenType.RIGHT_SHIFT)
                    || tokens.check(TokenType.UNSIGNED_RIGHT_SHIFT)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseAdditive());
            }
            return expression;
        }

        private Expression parseAdditive() {
            Expression expression = parseMultiplicative();
            while (tokens.check(TokenType.PLUS) || tokens.check(TokenType.MINUS)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseMultiplicative());
            }
            return expression;
        }

        private Expression parseMultiplicative() {
            Expression expression = parseUnary();
            while (tokens.check(TokenType.STAR)
                    || tokens.check(TokenType.SLASH)
                    || tokens.check(TokenType.PERCENT)) {
                Token operator = tokens.advance();
                expression = binary(expression, operator, parseUnary());
            }
            return expression;
        }

        private Expression parseUnary() {
            if (tokens.check(TokenType.INCREMENT) || tokens.check(TokenType.DECREMENT)) {
                Token op = tokens.advance();
                Token identifier = expect(
                        TokenType.IDENTIFIER,
                        "Expected a variable name after '" + op.lexeme() + "'");
                return new UpdateExpressionNode(op, identifier.lexeme(), true, op.location());
            }
            List<Object> prefixes = null;
            while (true) {
                if (tokens.check(TokenType.PLUS)
                        || tokens.check(TokenType.MINUS)
                        || tokens.check(TokenType.BITWISE_COMPLEMENT)
                        || tokens.check(TokenType.LOGICAL_NOT)) {
                    Token op = tokens.advance();
                    int count = prefixes == null ? 0 : prefixes.size();
                    checkPrefixDepth(count, op.location());
                    if (prefixes == null) {
                        prefixes = new ArrayList<>();
                    }
                    prefixes.add(op);
                    continue;
                }
                if (tokens.check(TokenType.LEFT_PAREN) && tokens.peek(2).is(TokenType.RIGHT_PAREN)) {
                    Optional<AbstractTypeParser<?>> castParser = typeRegistry.resolve(tokens.peek(1));
                    if (castParser.isPresent() && castParser.get().supports(tokens.peek(1).lexeme())) {
                        Token leftParen = tokens.advance(); // '('
                        int count = prefixes == null ? 0 : prefixes.size();
                        checkPrefixDepth(count, leftParen.location());
                        if (prefixes == null) {
                            prefixes = new ArrayList<>();
                        }
                        Token typeToken = tokens.peek();
                        AstNode parsedType = castParser.get().parse(tokens);
                        String typeName = parsedType.typeDescriptor()
                                .map(TypeDescriptor::typeName)
                                .orElse(typeToken.lexeme());
                        expect(TokenType.RIGHT_PAREN, DiagnosticCode.SYN_EXPECTED_TOKEN_MISSING,
                                "Expected ')' after cast type '" + typeName + "'");
                        prefixes.add(new PendingCast(typeName, leftParen.location()));
                        continue;
                    }
                }
                break;
            }
            Expression expression = parsePrimary();
            if ((tokens.check(TokenType.INCREMENT) || tokens.check(TokenType.DECREMENT))
                    && expression instanceof VariableReferenceNode reference) {
                Token op = tokens.advance();
                expression = new UpdateExpressionNode(op, reference.name(), false, op.location());
            }
            if (prefixes != null) {
                for (int i = prefixes.size() - 1; i >= 0; i--) {
                    Object prefix = prefixes.get(i);
                    if (prefix instanceof Token op) {
                        expression = new UnaryExpressionNode(op, expression, op.location());
                    } else if (prefix instanceof PendingCast cast) {
                        expression = new CastExpressionNode(cast.targetType(), expression, cast.location());
                    }
                }
            }
            return expression;
        }

        private void checkPrefixDepth(int prefixCount, SourceLocation location) {
            if (prefixCount + expressionDepth >= MAX_EXPRESSION_DEPTH) {
                throw syntaxError(
                        DiagnosticCode.SYN_INVALID_EXPRESSION,
                        "Expression nesting exceeds maximum supported depth of " + MAX_EXPRESSION_DEPTH,
                        location);
            }
        }

        private record PendingCast(String targetType, SourceLocation location) {}

        private Expression parsePrimary() {
            if (tokens.check(TokenType.TRUE) || tokens.check(TokenType.FALSE)) {
                Token literal = tokens.advance();
                return new BooleanLiteralNode(literal.lexeme(), literal.location());
            }
            if (tokens.check(TokenType.INTEGER_LITERAL)) {
                Token literal = tokens.advance();
                return new IntegerLiteralNode(literal.lexeme(), literal.location());
            }
            if (tokens.check(TokenType.FLOATING_POINT_LITERAL)) {
                Token literal = tokens.advance();
                return new FloatingPointLiteralNode(literal.lexeme(), literal.location());
            }
            if (tokens.check(TokenType.CHARACTER_LITERAL)) {
                Token literal = tokens.advance();
                return new CharacterLiteralNode(literal.lexeme(), literal.location());
            }
            if (tokens.check(TokenType.IDENTIFIER)) {
                Token identifier = tokens.advance();
                return new VariableReferenceNode(identifier.lexeme(), identifier.location());
            }
            if (tokens.match(TokenType.LEFT_PAREN)) {
                Token leftParen = tokens.previous();
                expressionDepth++;
                if (expressionDepth > MAX_EXPRESSION_DEPTH) {
                    throw syntaxError(
                            DiagnosticCode.SYN_INVALID_EXPRESSION,
                            "Expression nesting exceeds maximum supported depth of " + MAX_EXPRESSION_DEPTH,
                            leftParen.location());
                }
                try {
                    Expression expression = parseExpression();
                    expect(
                            TokenType.RIGHT_PAREN,
                            DiagnosticCode.SYN_EXPECTED_TOKEN_MISSING,
                            "Expected ')' to close the parenthesized expression opened at "
                                    + leftParen.location().formatCompact());
                    return expression;
                } finally {
                    expressionDepth--;
                }
            }

            Token actual = tokens.peek();
            DiagnosticCode code = actual.is(TokenType.EOF)
                    ? DiagnosticCode.SYN_UNEXPECTED_END_OF_INPUT
                    : DiagnosticCode.SYN_INVALID_EXPRESSION;
            throw syntaxError(
                    code,
                    "Expected an integer literal, variable name, unary operator, or '('; found "
                            + describe(actual),
                    actual.location(),
                    "Replace the unexpected token with a valid expression, or remove it if it is extra.");
        }

        private Expression binary(Expression left, Token operator, Expression right) {
            return new BinaryExpressionNode(
                    left,
                    operator,
                    right,
                    left.location().orElse(operator.location()));
        }

        private Token expect(TokenType type, String message) {
            return expect(type, DiagnosticCode.SYN_UNEXPECTED_TOKEN, message);
        }

        private Token expect(TokenType type, DiagnosticCode code, String message) {
            if (tokens.check(type)) {
                return tokens.advance();
            }
            Token actual = tokens.peek();
            DiagnosticCode actualCode = actual.is(TokenType.EOF)
                    && code == DiagnosticCode.SYN_UNEXPECTED_TOKEN
                    ? DiagnosticCode.SYN_UNEXPECTED_END_OF_INPUT
                    : code;
            throw syntaxError(actualCode, message + "; found " + describe(actual), actual.location());
        }

        private CompilerException syntaxError(
                DiagnosticCode code,
                String message,
                SourceLocation location) {
            CompilerException exception = new CompilerException(Diagnostic.error(
                    code,
                    message,
                    location,
                    null,
                    location == null ? null : SourceSpan.point(location)));
            diagnostics.report(exception.getDiagnostic());
            return exception;
        }

        private CompilerException syntaxError(
                DiagnosticCode code,
                String message,
                SourceLocation location,
                String details) {
            CompilerException exception = new CompilerException(
                    Diagnostic.error(
                            code,
                            message,
                            location,
                            details,
                            location == null ? null : SourceSpan.point(location)));
            diagnostics.report(exception.getDiagnostic());
            return exception;
        }

        private static String describe(Token token) {
            String lexeme = token.is(TokenType.EOF) ? "<EOF>" : "'" + token.lexeme() + "'";
            return token.type() + " " + lexeme + " at " + token.location().formatCompact();
        }
    }
}
