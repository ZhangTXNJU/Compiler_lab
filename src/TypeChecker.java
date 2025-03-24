import org.antlr.v4.runtime.tree.ParseTree;
import parser.SysYParser;
import parser.SysYParserBaseVisitor;
import parser.SysYParserBaseListener;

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

    private Type determineReturnType(SysYParser.FuncDefContext ctx) {
        // 假设函数定义的第一个子节点是返回类型
        // 这里需要根据实际的语法规则来确定返回类型
        // 示例代码中简单返回 IntType
        return IntType.getInstance();
    }

    // 假设的 determineParams 方法，需要根据实际语法规则实现
    private List<Type> determineParams(SysYParser.FuncFParamsContext ctx) {
        List<Type> paramTypes = new ArrayList<>();
        // 这里需要根据实际的语法规则来确定参数类型
        return paramTypes;
    }

    @Override
    public Void visitBlock(SysYParser.BlockContext ctx) {
        // 创建一个新的作用域，其父作用域为当前作用域
        Scope newScope = new Scope(currentScope);
        // 将新作用域压入作用域栈
        scopeStack.push(newScope);
        // 更新当前作用域为新作用域
        currentScope = newScope;

        // 依次访问代码块中的每个节点
        ctx.blockItem().forEach(this::visit);

        // 从作用域栈中弹出当前作用域
        scopeStack.pop();
        // 将当前作用域恢复为父级作用域
        currentScope = scopeStack.peek();

        return null;
    }

    @Override
    public Void visitVarDecl(SysYParser.VarDeclContext ctx) {
        for (SysYParser.VarDefContext varDefCtx : ctx.varDef()) {
            visit(varDefCtx);
        }
        return null;
    }

    @Override
    public Void visitVarDef(SysYParser.VarDefContext ctx) {
        String varName = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();
        if (currentScope.resolve(varName) != null) {
            ErrorHandler.reportError(ErrorType.REDEF_VAR, line, varName);
        } else {
            Type varType;
            if (ctx.constExp().isEmpty()) {
                varType = IntType.getInstance();
            } else {
                varType = new ArrayType(IntType.getInstance(), ctx.constExp().size());
            }
            currentScope.declare(new Symbol(varName, varType, line, false));
        }
        return null;
    }


    //@Override
    public Void visitAssignExp(SysYParser.AssignExpContext ctx) {
        String varName = ctx.lVal().IDENT().getText();
        int line = ctx.lVal().IDENT().getSymbol().getLine();
        Symbol symbol = currentScope.resolve(varName);
        if (symbol == null) {
            ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
        } else {
            Type leftType = symbol.getType();
            Type rightType = getExpressionType(ctx.exp());
            if (!leftType.isAssignableFrom(rightType)) {
                ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
            }
        }
        return null;
    }

    private Type getExpressionType(SysYParser.ExpContext ctx) {
        if (ctx instanceof SysYParser.PrimaryExpContext) {
            SysYParser.PrimaryExpContext primaryExpCtx = (SysYParser.PrimaryExpContext) ctx;
            if (primaryExpCtx.lVal() != null) {
                String varName = primaryExpCtx.lVal().IDENT().getText();
                Symbol symbol = currentScope.resolve(varName);
                if (symbol == null) {
                    int line = primaryExpCtx.lVal().IDENT().getSymbol().getLine();
                    ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
                    return null;
                }
                return symbol.getType();
            } else if (primaryExpCtx.NUMBER() != null) {
                return IntType.getInstance();
            }
        } else if (ctx instanceof SysYParser.FuncCallExpContext) {
            SysYParser.FuncCallExpContext funcCallExpCtx = (SysYParser.FuncCallExpContext) ctx;
            String funcName = funcCallExpCtx.IDENT().getText();
            int line = funcCallExpCtx.IDENT().getSymbol().getLine();
            Symbol symbol = currentScope.resolve(funcName);
            if (symbol == null) {
                ErrorHandler.reportError(ErrorType.UNDEF_FUNC, line, funcName);
                return null;
            }
            if (!symbol.isFunction()) {
                ErrorHandler.reportError(ErrorType.NOT_FUNC, line, funcName);
                return null;
            }
            FunctionType funcType = (FunctionType) symbol.getType();
            List<SysYParser.ExpContext> args = funcCallExpCtx.expList() != null ? funcCallExpCtx.expList().exp() : new ArrayList<>();
            if (args.size() != funcType.getParams().size()) {
                ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                return null;
            }
            for (int i = 0; i < args.size(); i++) {
                Type argType = getExpressionType(args.get(i));
                if (!funcType.getParams().get(i).isAssignableFrom(argType)) {
                    ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                    return null;
                }
            }
            return funcType.getReturnType();
        }
        return null;
    }

    @Override
    public Void visitReturnStmt(SysYParser.ReturnStmtContext ctx) {
        String funcName = currentScope.resolve("__current_func__").getName();
        int line = ctx.RETURN().getSymbol().getLine();
        Symbol funcSymbol = globalScope.resolve(funcName);
        if (funcSymbol != null) {
            FunctionType funcType = (FunctionType) funcSymbol.getType();
            Type returnType = getExpressionType(ctx.exp());
            if (returnType != null && !funcType.getReturnType().isAssignableFrom(returnType)) {
                ErrorHandler.reportError(ErrorType.RETURN_TYPE_MISMATCH, line);
            }
        }
        return null;
    }


    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    // 其他visit方法...
}

