import org.antlr.v4.runtime.tree.ParseTree;
import SysYParser.*;

import java.util.ArrayList;
import java.util.Deque;
import java.util.ArrayDeque;
import java.util.List;

public class TypeChecker extends SysYParserBaseVisitor<Void> {
    private final Scope globalScope = new Scope(null);
    private Scope currentScope = globalScope;
    private final Deque<Scope> scopeStack = new ArrayDeque<>();
    private final List<ErrorType> errors = new ArrayList<>();

    @Override
    public Void visitCompUnit(SysYParser.CompUnitContext ctx) {
        ctx.decl().forEach(this::visit);
        ctx.funcDef().forEach(this::visit);
        return null;
    }

    @Override
    public Void visitFuncDef(SysYParser.FuncDefContext ctx) {
        String name = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();

        if (globalScope.resolve(name) != null) {
            ErrorHandler.reportError(ErrorType.REDEF_FUNC, line, name);
            errors.add(ErrorType.REDEF_FUNC);
            return null;
        }

        Type returnType = determineReturnType(ctx);
        List<Type> params = determineParams(ctx.funcFParams());
        FunctionType funcType = new FunctionType(returnType, params);
        globalScope.declare(new Symbol(name, funcType, line, true));

        Scope funcScope = new Scope(currentScope);
        scopeStack.push(funcScope);
        currentScope = funcScope;

        visit(ctx.block());
        scopeStack.pop();
        currentScope = scopeStack.peek();

        return null;
    }

    // 其他visit方法...
}

