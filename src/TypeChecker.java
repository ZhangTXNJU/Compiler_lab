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
    private Type currentFuncReturnType = null;
    public static boolean hasError = false;


    @Override
    public Void visitCompUnit(SysYParser.CompUnitContext ctx) {
        printDebugInfo(ctx);
//        ctx.decl().forEach(this::visit);
//        ctx.funcDef().forEach(this::visit);
        scopeStack.push(globalScope);
        for (ParseTree child : ctx.children) {
            if (child instanceof SysYParser.DeclContext ||
                    child instanceof SysYParser.FuncDefContext) {
                visit(child);
            }
        }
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
            //hasError = true;
            return null;
        }

        Scope funcScope = new Scope(currentScope);
        scopeStack.push(funcScope);
        currentScope = funcScope;

        currentFuncReturnType = determineReturnType(ctx);
        List<Type> params = determineParams(ctx.funcFParams());
        FunctionType funcType = new FunctionType(currentFuncReturnType, params);
        globalScope.declare(new Symbol(name, funcType, line, true));

        visitFuncBlock(ctx.block());
        scopeStack.pop();
        currentFuncReturnType = null;
        currentScope = scopeStack.peek();

        return null;
    }

    private Type determineReturnType(SysYParser.FuncDefContext ctx) {
        printDebugInfo(ctx);
        if (ctx.funcType().getText().equals("int")) {
            return IntType.getInstance();
        } else if (ctx.funcType().getText().equals("void")) {
            return VoidType.getInstance();
        }
        return null;
    }


    private List<Type> determineParams(SysYParser.FuncFParamsContext ctx) {

        List<Type> paramTypes = new ArrayList<>();
        if (ctx != null) {
            for (SysYParser.FuncFParamContext paramCtx : ctx.funcFParam()) {
                Type paramType;
                if (paramCtx.bType().getChild(0).getText().equals("int")) {
                    if (!paramCtx.L_BRACKT().isEmpty()) {
                        int dimensions = paramCtx.L_BRACKT().size();
                       //处理数组类型，获取数组dimensions
                        paramType = new ArrayType(IntType.getInstance(), dimensions);
                    } else {
                        paramType = IntType.getInstance();
                    }
                } else {
                    paramType = null; // 目前只支持 int 类型，其他类型暂不处理
                }


                String varName = paramCtx.IDENT().getText();
                int line = paramCtx.IDENT().getSymbol().getLine();
                if (currentScope.resolveCurrentScope(varName) != null ) {
                    ErrorHandler.reportError(ErrorType.REDEF_VAR, line, varName);
                   // hasError = true;
                } else {
                    currentScope.declare(new Symbol(varName, paramType, line, false));
                    paramTypes.add(paramType);
                }

            }
        }
        return paramTypes;
    }


    @Override
    public Void visitBlock(SysYParser.BlockContext ctx) {
        printDebugInfo(ctx);
        Scope newScope = new Scope(currentScope);
        scopeStack.push(newScope);
        currentScope = newScope;

        for (ParseTree tree : ctx.blockItem()) {
            visit(tree);
        }

        scopeStack.pop();
        currentScope = scopeStack.peek();

        return null;
    }

    //this function is used to visit the blockItem for function, which is different from the visitBlock
    public void visitFuncBlock(SysYParser.BlockContext ctx){
        for (ParseTree tree : ctx.blockItem()) {
            visit(tree);
        }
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

        if (currentScope.resolveCurrentScope(varName) != null) {
            ErrorHandler.reportError(ErrorType.REDEF_VAR, line, varName);
        } else {
            Type varType;
            if (ctx.constExp().isEmpty()) {
                varType = IntType.getInstance();
            } else {
                // 检查每个维度表达式
                for (SysYParser.ConstExpContext constExp : ctx.constExp()) {
                    if (constExp != null && constExp.exp() != null) {
                        getExpType(constExp.exp());
                    }
                }
                varType = new ArrayType(IntType.getInstance(), ctx.constExp().size());
            }
            currentScope.declare(new Symbol(varName, varType, line, false));

            // 检查初始化值
            if (ctx.ASSIGN() != null && ctx.initVal() != null) {
                ParseTree initValTree = ctx.initVal().getChild(0);
                if (initValTree instanceof SysYParser.ExpContext) {
                    Type initValType = getExpType((SysYParser.ExpContext) initValTree);
                    if (initValType != null) {
                        if (varType instanceof IntType && !(initValType instanceof IntType)) {
                            ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
                        } else if (varType instanceof ArrayType && !(initValType instanceof ArrayType)) {
                            ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
                        }
                    }
                } else if (varType instanceof IntType) {
                    ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
                }
            }
        }
        return null;
    }


    @Override
    public Void visitLVal(SysYParser.LValContext ctx) {
        printDebugInfo(ctx);
        String varName = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();
        Symbol symbol = currentScope.resolve(varName);
        if (symbol == null) {
            symbol = globalScope.resolve(varName);
        }
        if (symbol == null) {
            ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
          //  hasError = true;
        } else {
            Type type = symbol.getType();
            List<TerminalNode> lBracktList = ctx.L_BRACKT();
            int bracketCount = lBracktList.size(); // 获取左方括号的数量，即下标访问的维数
            List<SysYParser.ExpContext> indexExps = ctx.exp();
            for (SysYParser.ExpContext exp : indexExps) {
                getExpType(exp);
            }//检查方括号内部的exp是否合法。
            if (type instanceof ArrayType) {
                ArrayType arrayType = (ArrayType) type;
                int arrayDimensions = arrayType.getDimensions(); // 获取数组的维数

                if (bracketCount > arrayDimensions) {
                    // 下标访问的维数超过了数组的维数，报告错误
                    ErrorHandler.reportError(ErrorType.NOT_ARRAY, line, varName);
                   // hasError = true;
                }
            } else if (bracketCount > 0) {
                // 尝试对非数组类型使用下标访问，报告错误
                ErrorHandler.reportError(ErrorType.NOT_ARRAY, line, varName);
             //   hasError = true;
            }
        }
        return null;
    }



    @Override
    public Void visitExp(SysYParser.ExpContext ctx) {
        printDebugInfo(ctx);
        Type expType = getExpType(ctx);
        // 这里可以添加其他逻辑，如果需要的话
        return null;
    }

    private Type getExpType(SysYParser.ExpContext ctx) {
        printDebugInfo(ctx);
        if (ctx.getChildCount() == 1) {
            ParseTree child = ctx.getChild(0);
            if (child instanceof SysYParser.NumberContext) {
                SysYParser.NumberContext numberCtx = (SysYParser.NumberContext) child;
                // 进一步检查 numberCtx 下的子节点是否为常量整数
                if (numberCtx.getChildCount() == 1 && numberCtx.getChild(0) instanceof TerminalNode) {
                    TerminalNode terminalNode = (TerminalNode) numberCtx.getChild(0);
                    if (terminalNode.getSymbol().getType() == SysYParser.INTEGER_CONST) {
                        return IntType.getInstance();
                    }
                }
            } else if (child instanceof SysYParser.LValContext) {
                SysYParser.LValContext lValCtx = (SysYParser.LValContext) child;
                String varName = lValCtx.IDENT().getText();
                int line = lValCtx.IDENT().getSymbol().getLine();
                Symbol symbol = currentScope.resolve(varName);
                if (symbol == null) {
                    symbol = globalScope.resolve(varName);
                }
                if (symbol == null) {
                    ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
                 //   hasError = true;
                    return null;
                } else if (!lValCtx.L_BRACKT().isEmpty()) {//只要有 [ 存在，就检查
                    //1.是否对非数组使用下标2.是否对数组使用下表越界，如果未月届就返回对应维数的数组类型
                    Type type = symbol.getType();
                    List<TerminalNode> lBracktList = lValCtx.L_BRACKT();
                    int bracketCount = lBracktList.size(); // 获取左方括号的数量，即下标访问的维数


                    List<SysYParser.ExpContext> indexExps = lValCtx.exp();
                    for (SysYParser.ExpContext exp : indexExps) {
                        getExpType(exp);
                    }//检查方括号内部的exp是否合法。


                    if (type instanceof ArrayType) {//handle array type,返回是什么类型
                        ArrayType arrayType = (ArrayType) type;
                        int arrayDimensions = arrayType.getDimensions(); // 获取数组的维数

                        if (bracketCount > arrayDimensions) {
                            // 下标访问的维数超过了数组的维数，报告错误
                            ErrorHandler.reportError(ErrorType.NOT_ARRAY, line, varName);
                    //        hasError = true;
                        } else if(bracketCount == arrayDimensions){
                            return IntType.getInstance();
                        }else{
                            return new ArrayType(arrayType.getElementType(),arrayDimensions - bracketCount);
                        }
                    } else if (bracketCount > 0) {
                        // 尝试对非数组类型使用下标访问，报告错误
                        ErrorHandler.reportError(ErrorType.NOT_ARRAY, line, varName);
                    //    hasError = true;
                    }
                    return null;
                } else if(lValCtx.L_BRACKT().isEmpty()&&symbol.getType() instanceof ArrayType){
                    return symbol.getType();
                }
                return symbol.getType();
            }
        } else {
            // 处理函数调用和二元表达式和unaryOp exp
            if (ctx.getChild(1).getText().equals("(")) {
                // 处理函数调用
                String name = ((TerminalNode) ctx.getChild(0)).getText();
                int line = ((TerminalNode) ctx.getChild(0)).getSymbol().getLine();
                Symbol symbol = currentScope.resolve(name);
                if (symbol == null) {
                    symbol = globalScope.resolve(name);
                }
                if (symbol == null) {
                    ErrorHandler.reportError(ErrorType.UNDEF_FUNC, line, name);
                 //   hasError = true;
                    return null;
                } else if (!symbol.isFunction()) {//对非函数类型的IDENT后面加括号
                    ErrorHandler.reportError(ErrorType.NOT_FUNC, line, name);
                 //   hasError = true;
                    return symbol.getType();
                }
                FunctionType funcType = (FunctionType) symbol.getType();
                List<ParseTree> args = new ArrayList<>();
                ParseTree expList = ctx.getChild(2);//expList是funcRParams类型
                for (int i = 0; i < expList.getChildCount(); i++) {
                    ParseTree argTree = expList.getChild(i);//argTree是param类型
                    if (argTree instanceof SysYParser.ParamContext) {
                        args.add(argTree);//args每一项都是param类型
                    }
                }
                if (args.size() != funcType.getParams().size()) {
                    ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                 //   hasError = true;
                    return funcType.getReturnType();
                }
                for (int i = 0; i < args.size(); i++) {
                    if (args.get(i) instanceof SysYParser.ParamContext) {
                        Type argType = getExpType((SysYParser.ExpContext) args.get(i).getChild(0));
                        if (!funcType.getParams().get(i).isAssignableFrom(argType)) {
                            ErrorHandler.reportError(ErrorType.PARAM_MISMATCH, line);
                  //          hasError = true;
                            return funcType.getReturnType();
                        }
                    } else {
                        return funcType.getReturnType();
                    }
                }
                return funcType.getReturnType();
            } else if(ctx.getChild(0) instanceof SysYParser.UnaryOpContext
            && ctx.getChild(1) instanceof SysYParser.ExpContext
            && ctx.getChildCount() == 2){
            //判断形如 x = -a;这样的表达式右边
                Type expType = getExpType((SysYParser.ExpContext) ctx.getChild(1));
                if(!(expType instanceof IntType)){
                    ErrorHandler.reportError(ErrorType.OP_TYPE_MISMATCH, ctx.getStart().getLine());
                //    hasError = true;
                }
                return expType;

            }else if(ctx.getChildCount() == 3 &&
                    ctx.getChild(0).getText().equals("(") &&
                    ctx.getChild(2).getText().equals(")")){
                return getExpType((SysYParser.ExpContext) ctx.getChild(1));
            }else {
                // 处理二元表达式
                ParseTree leftChild = ctx.getChild(0);
                ParseTree rightChild = ctx.getChild(2);
                Type leftType = null;
                Type rightType = null;

                if (rightChild instanceof SysYParser.ExpContext) {
                    rightType = getExpType((SysYParser.ExpContext) rightChild);
                } else if (rightChild instanceof TerminalNode) {
                    TerminalNode terminalNode = (TerminalNode) rightChild;
                    if (terminalNode.getSymbol().getType() == SysYParser.INTEGER_CONST) {
                        rightType = IntType.getInstance();
                    } else {
                        String varName = terminalNode.getText();
                        int line = terminalNode.getSymbol().getLine();
                        Symbol symbol = currentScope.resolve(varName);
                        if (symbol == null) {
                            symbol = globalScope.resolve(varName);
                        }
                        if (symbol == null) {
                            ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
                            //                          hasError = true;
                            return null;
                        }
                        rightType = symbol.getType();
                    }
                } else {

                    return null;
                }

                if (rightType != null && !rightType.isAssignableFrom(IntType.getInstance())) {//若当前右端不是int就报错
                    TerminalNode operatorNode = (TerminalNode) ctx.getChild(1);
                    int line = operatorNode.getSymbol().getLine();
                    ErrorHandler.reportError(ErrorType.OP_TYPE_MISMATCH, line);
                    return null;
                }


                if (leftChild instanceof SysYParser.ExpContext) {
                    leftType = getExpType((SysYParser.ExpContext) leftChild);
                } else if (leftChild instanceof TerminalNode) {
                    TerminalNode terminalNode = (TerminalNode) leftChild;
                    if (terminalNode.getSymbol().getType() == SysYParser.INTEGER_CONST) {
                        leftType = IntType.getInstance();
                    } else {
                        String varName = terminalNode.getText();
                        int line = terminalNode.getSymbol().getLine();
                        Symbol symbol = currentScope.resolve(varName);
                        if (symbol == null) {
                            symbol = globalScope.resolve(varName);
                        }
                        if (symbol == null) {
                            ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
 //                           hasError = true;
                            return null;
                        }
                        leftType = symbol.getType();
                    }
                } else {
                    return null;
                }

                if (leftType != null && rightType != null &&
                        (!leftType.isAssignableFrom(IntType.getInstance())//左边或者右边有一方不是int类型
                                ||!rightType.isAssignableFrom(IntType.getInstance()))) {
                    if (ctx.getChild(1) instanceof TerminalNode) {
                        TerminalNode operatorNode = (TerminalNode) ctx.getChild(1);
                        int line = operatorNode.getSymbol().getLine();
                        ErrorHandler.reportError(ErrorType.OP_TYPE_MISMATCH, line);

                    } else {
                        int line = ctx.getStart().getLine();
                        ErrorHandler.reportError(ErrorType.OP_TYPE_MISMATCH, line);

                    }
 //                   hasError = true;
                    return null;
                }
                return leftType;
            }
        }
        return null;
    }


    @Override
    public Void visitStmt(SysYParser.StmtContext ctx) {
        printDebugInfo(ctx);
        if (ctx.RETURN() != null) {
            int line = ctx.RETURN().getSymbol().getLine();
            if (ctx.getChildCount() > 2) {
                Type returnType = getExpType((SysYParser.ExpContext) ctx.getChild(1));
                if (returnType != null && currentFuncReturnType != null &&!currentFuncReturnType.isAssignableFrom(returnType)) {
                    ErrorHandler.reportError(ErrorType.RETURN_TYPE_MISMATCH, line);
     //               hasError = true;
                }
            }else if (currentFuncReturnType != null &&!(currentFuncReturnType instanceof VoidType)) {
                ErrorHandler.reportError(ErrorType.RETURN_TYPE_MISMATCH, line);
    //            hasError = true;
            }
        } else if (ctx.lVal() != null && ctx.ASSIGN() != null && ctx.exp() != null) {
            SysYParser.LValContext lValCtx = ctx.lVal();
            String varName = lValCtx.IDENT().getText();
            int line = lValCtx.IDENT().getSymbol().getLine();
            Symbol symbol = currentScope.resolve(varName);

            if(symbol == null){
                symbol = globalScope.resolve(varName);
            }
            if (symbol == null) {
                ErrorHandler.reportError(ErrorType.UNDEF_VAR, line, varName);
     //           hasError = true;
            } else if (symbol.isFunction()) {
                ErrorHandler.reportError(ErrorType.INVALID_ASSIGN_LHS, line);
    //            hasError = true;
            } else {

                Type leftType = symbol.getType();
                if(leftType instanceof ArrayType){

                    List<SysYParser.ExpContext> indexExps = lValCtx.exp();
                    for (SysYParser.ExpContext exp : indexExps) {
                        getExpType(exp);
                    }//检查方括号内部的exp是否合法。


                    //检查当前lVal是否是数组类型，如果是，检查维数是否匹配，并且检查数组每个方括号内部的exp
                    System.out.println("dimentions:"+ ((ArrayType) leftType).getDimensions());
                    System.out.println("l_brackts::"+lValCtx.L_BRACKT().size());
                    if(((ArrayType) leftType).getDimensions() - lValCtx.L_BRACKT().size() == 0){
                        leftType = IntType.getInstance();
                    }else if(((ArrayType) leftType).getDimensions() < lValCtx.L_BRACKT().size()){
                        ErrorHandler.reportError(ErrorType.NOT_ARRAY,line,varName);
                        return null;
                    } else {
                        leftType = new ArrayType(IntType.getInstance(),((ArrayType) leftType).getDimensions() - lValCtx.L_BRACKT().size());
                    }
                }
                Type rightType = getExpType(ctx.exp());
                if (!leftType.isAssignableFrom(rightType)) {
                    ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
     //               hasError = true;
                }
            }
        }else if (ctx.exp() != null && ctx.getChildCount() == 2) {
            // 处理形如 exp; 的语句
            getExpType(ctx.exp());
        }else {
            for (int i = 0; i < ctx.getChildCount(); i++) {
                visit(ctx.getChild(i));
            }
        }
        return null;
    }

    private Type getCondType(SysYParser.CondContext ctx) {
        printDebugInfo(ctx);

        // Base case: single exp
        if (ctx.exp() != null) {
            return getExpType(ctx.exp());
        }

        // Handle relational operations (LT, GT, LE, GE, EQ, NEQ)
        // and logical operations (AND, OR)
        List<SysYParser.CondContext> conditions = ctx.cond();
        Type leftType = getCondType(conditions.get(0));
        Type rightType = getCondType(conditions.get(1));

        // Check if both operands are valid integer types
        if (leftType == null || rightType == null) {
            return null;
        }

        if (!leftType.isAssignableFrom(rightType)) {
            ErrorHandler.reportError(ErrorType.OP_TYPE_MISMATCH, ctx.getStart().getLine());
  //          hasError = true;
            return null;
        }

        return IntType.getInstance();
    }

    @Override
    public Void visitCond(SysYParser.CondContext ctx) {
        printDebugInfo(ctx);
        Type condType = getCondType(ctx);

        if (condType != null && !(condType.isAssignableFrom(IntType.getInstance()))) {
            ErrorHandler.reportError(ErrorType.OP_TYPE_MISMATCH, ctx.getStart().getLine());
//            hasError = true;
        }

        return null;
    }

    public boolean hasErrors() {
        return hasError;
    }

    @Override
    public Void visitConstDecl(SysYParser.ConstDeclContext ctx) {
        printDebugInfo(ctx);
        // Similar to visitVarDecl, visit each constDef
        for (ParseTree tree : ctx.constDef()) {
            visit(tree);
        }
        return null;
    }

    @Override
    public Void visitConstDef(SysYParser.ConstDefContext ctx) {
        printDebugInfo(ctx);
        String constName = ctx.IDENT().getText();
        int line = ctx.IDENT().getSymbol().getLine();

        if (currentScope.resolveCurrentScope(constName) != null) {
            ErrorHandler.reportError(ErrorType.REDEF_VAR, line, constName);
//            hasError = true;
        } else {
            Type constType;
            if (ctx.constExp().isEmpty()) {
                constType = IntType.getInstance();
            } else {
                constType = new ArrayType(IntType.getInstance(), ctx.constExp().size());
            }
            currentScope.declare(new Symbol(constName, constType, line, false));

            // Check initialization value
            ParseTree initValTree = ctx.constInitVal().getChild(0);
            if (initValTree instanceof SysYParser.ConstExpContext) {
                Type initValType = getExpType(((SysYParser.ConstExpContext) initValTree).exp());
                if (initValType != null) {
                    // Check if initialization type matches const type
                    if (constType instanceof IntType && !(initValType instanceof IntType)) {
                        ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
 //                       hasError = true;
                    } else if (constType instanceof ArrayType && !(initValType instanceof ArrayType)) {
                        ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
 //                       hasError = true;
                    }
                }
            } else {
                if (constType instanceof IntType) {
                    ErrorHandler.reportError(ErrorType.ASSIGN_TYPE_MISMATCH, line);
 //                   hasError = true;
                }
            }
        }
        return null;
    }

    @Override
    public Void visitConstInitVal(SysYParser.ConstInitValContext ctx) {
        printDebugInfo(ctx);
        if (ctx.constExp() != null) {
            visit(ctx.constExp());
        } else {
            // Handle array initialization
            for (SysYParser.ConstInitValContext initVal : ctx.constInitVal()) {
                visit(initVal);
            }
        }
        return null;
    }

    @Override
    public Void visitConstExp(SysYParser.ConstExpContext ctx) {
        printDebugInfo(ctx);
        if (ctx.exp() != null) {
            Type expType = getExpType(ctx.exp());
            if (expType != null && !(expType instanceof IntType)) {
                ErrorHandler.reportError(ErrorType.OP_TYPE_MISMATCH, ctx.getStart().getLine());
 //               hasError = true;
            }
        }
        return null;
    }

    // 其他visit方法...
}