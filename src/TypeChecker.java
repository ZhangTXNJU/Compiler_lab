import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.TerminalNode;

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
        printDebugInfo(ctx);
        ctx.decl().forEach(this::visit);
        ctx.funcDef().forEach(this::visit);
        return null;
    }

    private void printDebugInfo(ParseTree ctx) {
        String nodeType = ctx.getClass().getSimpleName();
        String nodeText = ctx.getText();
        int line = ctx instanceof ParserRuleContext ? ((ParserRuleContext) ctx).getStart().getLine() : -1;
        System.out.println("当前节点类型: " + nodeType);
        System.out.println("节点文本: " + nodeText);
        System.out.println("行号: " + line);
    }

    @Override
    public Void visitFuncDef(SysYParser.FuncDefContext ctx) {
        printDebugInfo(ctx);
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
        printDebugInfo(ctx);
        if (ctx.funcType().getText().equals("int")) {
            return IntType.getInstance();
        }
        return null; // 这里假设 void 类型暂时不处理，可根据需要完善
    }

    private List<Type> determineParams(SysYParser.FuncFParamsContext ctx) {
        //printDebugInfo(ctx);
        List<Type> paramTypes = new ArrayList<>();
        if (ctx != null) {
            for (SysYParser.FuncFParamContext paramCtx : ctx.funcFParam()) {
                Type paramType;
                if (paramCtx.bType().getText().equals("int")) {
                    if (paramCtx.L_BRACKT() != null) {
                        // 数组类型，这里简单假设只有一维数组，可根据实际完善
                        paramType = new ArrayType(IntType.getInstance(), 1);
                    } else {
                        paramType = IntType.getInstance();
                    }
                } else {
                    paramType = null; // 目前只支持 int 类型，其他类型暂不处理
                }
                paramTypes.add(paramType);
            }
        }
        return paramTypes;
    }

    @Override
    public Void visitBlock(SysYParser.BlockContext ctx) {
        // 创建一个新的作用域，其父作用域为当前作用域
        printDebugInfo(ctx);
        Scope newScope = new Scope(currentScope);
        // 将新作用域压入作用域栈
        scopeStack.push(newScope);
        // 更新当前作用域为新作用域
        currentScope = newScope;

        // 依次访问代码块中的每个节点
        for (ParseTree tree : ctx.blockItem()) {
            visit(tree);
        }

        // 从作用域栈中弹出当前作用域
        scopeStack.pop();
        // 将当前作用域恢复为父级作用域
        currentScope = scopeStack.peek();

        return null;
    }

    @Override
    public Void visitVarDecl(SysYParser.VarDeclContext ctx) {
        printDebugInfo(ctx);
        for (ParseTree tree : ctx.varDef()) {
            visit(tree);
        }
        return null;
    }

    @Override
    public Void visitVarDef(SysYParser.VarDefContext ctx) {
        printDebugInfo(ctx);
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

    @Override
    public Void visitExp(SysYParser.ExpContext ctx) {
        // 处理赋值表达式，这里假设赋值表达式是 ExpContext 的一种形式
        printDebugInfo(ctx);
        if (ctx.getChildCount() > 1 && ctx.getChild(1).getText().equals("=")) {
            TerminalNode varNameNode = (TerminalNode) ctx.getChild(0).getChild(0);
            String varName = varNameNode.getText();
            int line = varNameNode.getSymbol().getLine();
            Symbol symbol = currentScope.resolve(varName);
            if (symbol == null) {
                ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
            } else {
                Type leftType = symbol.getType();
                Type rightType = getExpressionType(ctx);
                if (!leftType.isAssignableFrom(rightType)) {
                    ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
                }
            }
        }
        // 处理其他表达式情况
        getExpressionType(ctx);

        return null;
    }

    private Type getExpressionType(SysYParser.ExpContext ctx) {
        printDebugInfo(ctx);
        if (ctx.getChildCount() == 1) {
            ParseTree child = ctx.getChild(0);
            if (child instanceof TerminalNode) {
                TerminalNode terminalNode = (TerminalNode) child;
                if (terminalNode.getSymbol().getType() == SysYParser.INTEGER_CONST) {
                    return IntType.getInstance();
                }
            } else if (child.getChildCount() > 0 && child.getChild(0).getText().equals(SysYParser.IDENT)) {
                String name = ((TerminalNode) child.getChild(0)).getText();
                int line = ((TerminalNode) child.getChild(0)).getSymbol().getLine();
                Symbol symbol = currentScope.resolve(name);
                if (symbol == null) {
                    ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, name);
                    return null;
                }
                if (symbol.isFunction()) {
                    FunctionType funcType = (FunctionType) symbol.getType();
                    List<ParseTree> args = new ArrayList<>();
                    if (child.getChildCount() > 2) {
                        ParseTree expList = child.getChild(2);
                        for (int i = 0; i < expList.getChildCount(); i++) {
                            ParseTree argTree = expList.getChild(i);
                            if (argTree instanceof SysYParser.ExpContext) {
                                args.add(argTree);
                            }
                        }
                    }
                    if (args.size() != funcType.getParams().size()) {
                        ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                        return null;
                    }
                    for (int i = 0; i < args.size(); i++) {
                        Type argType = getExpressionType((SysYParser.ExpContext) args.get(i));
                        if (!funcType.getParams().get(i).isAssignableFrom(argType)) {
                            ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                            return null;
                        }
                    }
                    return funcType.getReturnType();
                } else {
                    return symbol.getType();
                }
            } else if (child instanceof SysYParser.LValContext) {
                SysYParser.LValContext lValCtx = (SysYParser.LValContext) child;
                String varName = lValCtx.IDENT().getText();
                Symbol symbol = currentScope.resolve(varName);
                if (symbol == null) {
                    int line = lValCtx.IDENT().getSymbol().getLine();
                    ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
                    return null;
                }
                return symbol.getType();
            }
        } else if (ctx.getChildCount() > 1) {
            // 处理二元运算符表达式，这里简单假设只有 int 类型参与运算，可根据需要完善
            Type leftType = getExpressionType((SysYParser.ExpContext) ctx.getChild(0));
            Type rightType = getExpressionType((SysYParser.ExpContext) ctx.getChild(2));
            if (leftType != null && rightType != null && leftType.isAssignableFrom(rightType) && leftType instanceof IntType) {
                return IntType.getInstance();
            }
        }
        return null;
    }


    @Override
    public Void visitStmt(SysYParser.StmtContext ctx) {
        printDebugInfo(ctx);
        if (ctx.getChildCount() > 0) {
            if (ctx.RETURN() != null) {//处理RETURN语句，检查和当前函数需要返回的类型是否匹配
//                String funcName = currentScope.resolve("__current_func__").getName();
//                int line = ((TerminalNode) ctx.getChild(0)).getSymbol().getLine();
//                Symbol funcSymbol = globalScope.resolve(funcName);
//                if (funcSymbol != null) {
//                    FunctionType funcType = (FunctionType) funcSymbol.getType();
//                    if (ctx.getChildCount() > 1) {
//                        Type returnType = getExpressionType((SysYParser.ExpContext) ctx.getChild(1));
//                        if (returnType != null &&!funcType.getReturnType().isAssignableFrom(returnType)) {
//                            ErrorHandler.reportError(ErrorType.RETURN_TYPE_MISMATCH, line);
//                        }
//                    }
//                }
            } else if (ctx.getChild(0) instanceof TerminalNode
                    && ((TerminalNode) ctx.getChild(0)).getSymbol().getType() == SysYParser.IDENT) {
                String varOrFuncName = ((TerminalNode) ctx.getChild(0)).getText();
                int line = ((TerminalNode) ctx.getChild(0)).getSymbol().getLine();
                Symbol symbol = currentScope.resolve(varOrFuncName);
                if (symbol == null) {
                    // 尝试在全局作用域中查找
                    symbol = globalScope.resolve(varOrFuncName);
                    if (symbol == null) {
                        // 如果在全局作用域中也未找到，报错
                        ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varOrFuncName);
                    }
                } else if (symbol.isFunction()) {
                    // 如果是函数，检查函数调用的参数
                    if (ctx.getChildCount() > 1) {
                        FunctionType funcType = (FunctionType) symbol.getType();
                        List<ParseTree> args = new ArrayList<>();
                        ParseTree expList = ctx.getChild(1);
                        for (int i = 0; i < expList.getChildCount(); i++) {
                            ParseTree argTree = expList.getChild(i);
                            if (argTree instanceof SysYParser.ExpContext) {
                                args.add(argTree);
                            }
                        }
                        if (args.size() != funcType.getParams().size()) {
                            ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                        } else {
                            for (int i = 0; i < args.size(); i++) {
                                Type argType = getExpressionType((SysYParser.ExpContext) args.get(i));
                                if (!funcType.getParams().get(i).isAssignableFrom(argType)) {
                                    ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                                }
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    public boolean hasErrors() {
        return !errors.isEmpty();
    }

    // 其他visit方法...
}