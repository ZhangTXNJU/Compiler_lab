import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.tree.ParseTree;
import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.llvm4j.llvm4j.*;
import org.llvm4j.llvm4j.Module;
import org.llvm4j.optional.Option;
import org.llvm4j.optional.Result;
import org.bytedeco.llvm.LLVM.LLVMBasicBlockRef;
import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.bytedeco.llvm.LLVM.LLVMValueRef;


import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.Stack;

import static org.bytedeco.llvm.global.LLVM.LLVMGetFirstGlobal;

public class IRGenerator extends SysYParserBaseVisitor<Value> implements AutoCloseable {
    private final Context context;
    private final IRBuilder builder;
    private final Module mod;
    private final IntegerType i32;
    private final File outputFile;

    private final Map<String, Value> globalVars = new HashMap<>();
    //private final Map<String, Value> localVars = new HashMap<>();
    private final Map<String, org.llvm4j.llvm4j.Type> functionReturnTypes = new HashMap<>();

    private ValueScope currentScope;
    private static class LoopBlocks {
        BasicBlock condBlock;
        BasicBlock afterBlock;

        LoopBlocks(BasicBlock condBlock, BasicBlock afterBlock) {
            this.condBlock = condBlock;
            this.afterBlock = afterBlock;
        }
    }

    private final Stack<LoopBlocks> loopStack = new Stack<>();

    private void printDebugInfo(ParseTree ctx) {
        String nodeType = ctx.getClass().getSimpleName();
        String nodeText = ctx.getText();
        int line = ctx instanceof ParserRuleContext ? ((ParserRuleContext) ctx).getStart().getLine() : -1;
        System.out.println("当前节点类型: " + nodeType);
        System.out.println("节点文本: " + nodeText);
        System.out.println("行号: " + line);
    }

    @Override
    public Value visitDecl(SysYParser.DeclContext ctx) {
        printDebugInfo(ctx);
        if (ctx.constDecl() != null) {
            return visit(ctx.constDecl());
        } else if (ctx.varDecl() != null) {
            return visit(ctx.varDecl());
        }
        throw new RuntimeException("Invalid declaration type");
    }

    @Override
    public Value visitConstDecl(SysYParser.ConstDeclContext ctx) {
        printDebugInfo(ctx);
        ctx.constDef().forEach(this::visit);
        return null;
    }



//    @Override
//    public Value visitConstDef(SysYParser.ConstDefContext ctx) {
//        printDebugInfo(ctx);
//        String constName = ctx.IDENT().getText();
//        Value value;
//
//        boolean isGlobal = builder.getInsertionBlock().isNone();
//
//        if (isGlobal) {
//            Option<AddressSpace> addressSpace = Option.empty();
//            Result<GlobalVariable, AssertionError> result =
//                    mod.addGlobalVariable(constName, i32, addressSpace);
//
//            try {
//                GlobalVariable globalVar = result.unwrap();
//                value = globalVar;
//
//                Value initVal = visit(ctx.constInitVal());
//                if (initVal instanceof Constant) {
//                    globalVar.setInitializer((Constant)initVal);
//                } else {
//                    throw new RuntimeException("Constant initializer required for const variable: " + constName);
//                }
//                globalVars.put(constName, value);
//            } catch (AssertionError e) {
//                throw new RuntimeException("Failed to create global constant: " + constName, e);
//            }
//        } else {
//            // 局部常量使用普通的局部变量分配
//            value = builder.buildAlloca(i32, Option.of(constName));
//            Value initVal = visit(ctx.constInitVal());
//            builder.buildStore(value, initVal);
//            currentScope.declare(constName, value);
//        }
//        return value;
//    }


    @Override
    public Value visitConstDef(SysYParser.ConstDefContext ctx) {
        printDebugInfo(ctx);
        String constName = ctx.IDENT().getText();
        Value value;

        boolean isGlobal = builder.getInsertionBlock().isNone();

        if (isGlobal) {
            Option<AddressSpace> addressSpace = Option.empty();
            Result<GlobalVariable, AssertionError> result =
                    mod.addGlobalVariable(constName, i32, addressSpace);

            try {
                GlobalVariable globalVar = result.unwrap();
                value = globalVar;

                // 获取初始值
                Value initVal = visit(ctx.constInitVal());

                // 如果是负数表达式，需要计算出常量值
                if (ctx.constInitVal().constExp().exp().unaryOp() != null &&
                        ctx.constInitVal().constExp().exp().unaryOp().MINUS() != null) {

                    // 获取数值
                    String numText = ctx.constInitVal().constExp().exp().exp(0).number().INTEGER_CONST().getText();
                    try {
                        // 使用long解析再转换为int，确保处理边界值
                        long longValue = Long.decode(numText);
                        // 对于负数，直接取负
                        longValue = -longValue;
                        Constant constVal = i32.getConstant((int)longValue, false);
                        globalVar.setInitializer(constVal);
                        globalVars.put(constName, value);
                        return value;
                    } catch (NumberFormatException e) {
                        throw new RuntimeException("Invalid number format: " + numText);
                    }
                }

                // 处理其他情况
                if (initVal instanceof Constant) {
                    globalVar.setInitializer((Constant)initVal);
                } else {
                    throw new RuntimeException("Constant initializer required for const variable: " + constName);
                }
                globalVars.put(constName, value);

            } catch (AssertionError e) {
                throw new RuntimeException("Failed to create global constant: " + constName, e);
            }
        } else {
            // 局部常量处理保持不变
            value = builder.buildAlloca(i32, Option.of(constName));
            Value initVal = visit(ctx.constInitVal());
            builder.buildStore(value, initVal);
            currentScope.declare(constName, value);
        }
        return value;
    }

    @Override
    public Value visitConstInitVal(SysYParser.ConstInitValContext ctx) {
        printDebugInfo(ctx);
        return visit(ctx.constExp());
    }

    @Override
    public Value visitConstExp(SysYParser.ConstExpContext ctx) {
        printDebugInfo(ctx);
        return visit(ctx.exp());
    }

    @Override
    public Value visitVarDecl(SysYParser.VarDeclContext ctx) {
        printDebugInfo(ctx);
        ctx.varDef().forEach(this::visit);
        return null;
    }

//    @Override
//    public Value visitVarDef(SysYParser.VarDefContext ctx) {
//        printDebugInfo(ctx);
//        String varName = ctx.IDENT().getText();
//        Value value;
//
//        boolean isGlobal = builder.getInsertionBlock().isNone();
//
//        if (isGlobal) {
//            Option<AddressSpace> addressSpace = Option.empty();
//            Result<GlobalVariable, AssertionError> result =
//                    mod.addGlobalVariable(varName, i32, addressSpace);
//
//            try {
//                GlobalVariable globalVar = result.unwrap();
//                value = globalVar;
//
//                if (ctx.ASSIGN() != null) {
//                    Value initVal = visit(ctx.initVal());
//                    if (initVal instanceof Constant) {
//                        globalVar.setInitializer((Constant)initVal);
//                    }
//                } else {
//                    globalVar.setInitializer(i32.getConstantNull());
//                }
//                globalVars.put(varName, value);
//            } catch (AssertionError e) {
//                throw new RuntimeException("Failed to create global variable: " + varName, e);
//            }
//        } else {
//            value = builder.buildAlloca(i32, Option.of(varName));
//            if (ctx.ASSIGN() != null) {
//                Value initVal = visit(ctx.initVal());
//                builder.buildStore(value, initVal);
//            }
//            currentScope.declare(varName, value);  // 使用作用域声明局部变量
//        }
//        return value;
//    }

    @Override
    public Value visitVarDef(SysYParser.VarDefContext ctx) {
        printDebugInfo(ctx);
        String varName = ctx.IDENT().getText();
        Value value;

        boolean isGlobal = builder.getInsertionBlock().isNone();

        if (isGlobal) {
            Option<AddressSpace> addressSpace = Option.empty();
            Result<GlobalVariable, AssertionError> result =
                    mod.addGlobalVariable(varName, i32, addressSpace);

            try {
                GlobalVariable globalVar = result.unwrap();
                value = globalVar;

                if (ctx.ASSIGN() != null) {
                    // 检查是否是负数表达式
                    if (ctx.initVal().exp().unaryOp() != null &&
                            ctx.initVal().exp().unaryOp().MINUS() != null &&
                            ctx.initVal().exp().exp(0).number() != null) {

                        // 获取数值
                        String numText = ctx.initVal().exp().exp(0).number().INTEGER_CONST().getText();
                        try {
                            // 使用long解析再转换为int，确保处理边界值
                            long longValue = Long.decode(numText);
                            // 对于负数，直接取负
                            longValue = -longValue;
                            Constant constVal = i32.getConstant((int)longValue, false);
                            globalVar.setInitializer(constVal);
                        } catch (NumberFormatException e) {
                            throw new RuntimeException("Invalid number format: " + numText);
                        }
                    } else {
                        Value initVal = visit(ctx.initVal());
                        if (initVal instanceof Constant) {
                            globalVar.setInitializer((Constant)initVal);
                        }
                    }
                } else {
                    globalVar.setInitializer(i32.getConstantNull());
                }
                globalVars.put(varName, value);
            } catch (AssertionError e) {
                throw new RuntimeException("Failed to create global variable: " + varName, e);
            }
        } else {
            // 局部变量处理保持不变
            value = builder.buildAlloca(i32, Option.of(varName));
            if (ctx.ASSIGN() != null) {
                Value initVal = visit(ctx.initVal());
                builder.buildStore(value, initVal);
            }
            currentScope.declare(varName, value);
        }
        return value;
    }

    @Override
    public Value visitLVal(SysYParser.LValContext ctx) {
        printDebugInfo(ctx);
        String varName = ctx.IDENT().getText();

        // 先在作用域链中查找变量
        Value ptr = currentScope.resolve(varName);
        if (ptr == null) {
            // 如果在作用域中找不到，则查找全局变量
            ptr = globalVars.get(varName);
        }
        if (ptr == null) {
            throw new RuntimeException("Undefined variable: " + varName);
        }

        ParserRuleContext parent = ctx.getParent();
        boolean isStore = parent instanceof SysYParser.StmtContext &&
                ((SysYParser.StmtContext) parent).lVal() == ctx &&
                ((SysYParser.StmtContext) parent).ASSIGN() != null;

        if (isStore) {
            return ptr;
        } else {
            Option<BasicBlock> currentBlock = builder.getInsertionBlock();
            if (currentBlock.isNone()) {
                throw new RuntimeException("No valid insertion point for load instruction");
            }
            System.out.println("buildLoad来辣！!!!!!!!!!!!!!!!!!!!!!!");
            printDebugInfo(ctx);
            return builder.buildLoad(ptr, Option.of(varName + "_val"));
        }
    }



    @Override
    public Value visitInitVal(SysYParser.InitValContext ctx) {
        return visit(ctx.exp());
    }


    public IRGenerator(String outputPath) {
        this.context = new Context();
        this.builder = context.newIRBuilder();
        this.mod = context.newModule("module");
        // 添加数据布局
       // this.mod.setDataLayout("e-m:e-p270:32:32-p271:32:32-p272:64:64-i64:64-f80:128-n8:16:32:64-S128");
        this.i32 = context.getInt32Type();
        this.outputFile = new File(outputPath);
    }

    @Override
    public void close() {
        builder.deallocate();
        mod.deallocate();
        context.deallocate();
    }

    @Override
    public Value visitProgram(SysYParser.ProgramContext ctx) {

        printDebugInfo(ctx);
        visit(ctx.compUnit());
        mod.dump(Option.of(outputFile));
        return null;
    }

    @Override
    public Value visitCompUnit(SysYParser.CompUnitContext ctx) {
        printDebugInfo(ctx);
        // First process all declarations (including global variables)
        if (ctx.decl() != null) {
            ctx.decl().forEach(this::visit);
        }
        // Then process function definitions
        if (ctx.funcDef() != null) {
            ctx.funcDef().forEach(this::visit);
        }
        return null;
    }


    @Override
    public Value visitFuncDef(SysYParser.FuncDefContext ctx) {
        printDebugInfo(ctx);
        String funcName = ctx.IDENT().getText();

        // 创建新的函数作用域
        ValueScope oldScope = currentScope;
        currentScope = new ValueScope(null);  // 函数作用域不继承外部作用域
        boolean isVoidFunction = ctx.funcType().VOID() != null;
        org.llvm4j.llvm4j.Type returnLLVMType = ctx.funcType().INT() != null ?
                i32 : context.getVoidType();
        org.llvm4j.llvm4j.Type returnType = isVoidFunction ?
                context.getVoidType() : i32;

        functionReturnTypes.put(funcName, returnType);

        java.util.List<org.llvm4j.llvm4j.Type> paramLLVMTypes = new java.util.ArrayList<>();
        if (ctx.funcFParams() != null) {
            for (SysYParser.FuncFParamContext param : ctx.funcFParams().funcFParam()) {
                paramLLVMTypes.add(i32);
            }
        }

        var funcType = context.getFunctionType(
                returnLLVMType,
                paramLLVMTypes.toArray(new org.llvm4j.llvm4j.Type[0]),
                false
        );
        var function = mod.addFunction(funcName, funcType);

        BasicBlock entryBlock = context.newBasicBlock("entry");
        function.addBasicBlock(entryBlock);
        builder.positionAfter(entryBlock);

        if (ctx.funcFParams() != null) {
            var params = ctx.funcFParams().funcFParam();
            var funcParams = function.getParameters();
            for (int i = 0; i < params.size(); i++) {
                String paramName = params.get(i).IDENT().getText();
                Value paramAlloc = builder.buildAlloca(i32, Option.of(paramName));
                builder.buildStore(paramAlloc, funcParams[i]);
                currentScope.declare(paramName, paramAlloc);
            }
        }

        visit(ctx.block());
// 检查最后一个基本块是否有终止指令
        Option<BasicBlock> lastBlock = builder.getInsertionBlock();
        if (lastBlock.isSome() && !hasTerminator(lastBlock)) {
            if (isVoidFunction) {
                builder.buildReturn(Option.empty());  // 添加 ret void
            } else {
                // 对于非void函数，如果没有return语句，添加一个默认返回值0
               // builder.buildReturn(Option.of(i32.getConstant(0, false)));
            }
        }

        // 恢复原作用域
        currentScope = oldScope;
        return function;
    }


    @Override
    public Value visitStmt(SysYParser.StmtContext ctx) {
        printDebugInfo(ctx);

        // 安全地获取当前函数
        Option<BasicBlock> currentBlockOpt = builder.getInsertionBlock();
        if (currentBlockOpt.isNone()) {
            throw new RuntimeException("No valid insertion block");
        }

        BasicBlock currentBlock = currentBlockOpt.unwrap();
        Option<Function> functionOpt = currentBlock.getFunction();
        if (functionOpt.isNone()) {
            throw new RuntimeException("No valid function");
        }

        Function currentFunction = functionOpt.unwrap();

        if (ctx.WHILE() != null) {
            BasicBlock condBlock = context.newBasicBlock("whileCond");
            BasicBlock loopBody = context.newBasicBlock("whileBody");
            BasicBlock afterLoop = context.newBasicBlock("whileNext");

            currentFunction.addBasicBlock(condBlock);
            currentFunction.addBasicBlock(loopBody);
            currentFunction.addBasicBlock(afterLoop);

            loopStack.push(new LoopBlocks(condBlock, afterLoop));

            builder.buildBranch(condBlock);
            builder.positionAfter(condBlock);

            Value condition = visit(ctx.cond());
            Value condAsInt = builder.buildZeroExt(condition, i32, Option.of("cond_"));
            Value finalCond = builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    condAsInt,
                    i32.getConstant(0, false),
                    Option.of("cond_")
            );

            builder.buildConditionalBranch(finalCond, loopBody, afterLoop);

            builder.positionAfter(loopBody);
            visit(ctx.stmt(0));

            // 检查插入点是否有效
            if (builder.getInsertionBlock().isSome()) {
                builder.buildBranch(condBlock);
            }

            builder.positionAfter(afterLoop);
            loopStack.pop();

        } else if (ctx.IF() != null) {
            // 处理 if 语句
            Value condition = visit(ctx.cond());
            Value condAsInt = builder.buildZeroExt(condition, i32, Option.of("cond_"));
            Value finalCond = builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    condAsInt,
                    i32.getConstant(0, false),
                    Option.of("cond_")
            );

            BasicBlock thenBlock = context.newBasicBlock("if_true_");
            BasicBlock mergeBlock = context.newBasicBlock("if_next_");
            currentFunction.addBasicBlock(thenBlock);
            currentFunction.addBasicBlock(mergeBlock);

            BasicBlock elseBlock = null;
            if (ctx.stmt(1) != null) {
                elseBlock = context.newBasicBlock("if_false_");
                currentFunction.addBasicBlock(elseBlock);
                builder.buildConditionalBranch(finalCond, thenBlock, elseBlock);
            } else {
                builder.buildConditionalBranch(finalCond, thenBlock, mergeBlock);
            }

            // 处理 then 分支
            builder.positionAfter(thenBlock);
            visit(ctx.stmt(0));
            if (!hasTerminator(builder.getInsertionBlock())) {
                builder.buildBranch(mergeBlock);
            }

            // 处理 else 或 else if 分支
            if (ctx.stmt(1) != null) {
                builder.positionAfter(elseBlock);
                visit(ctx.stmt(1));
                if (!hasTerminator(builder.getInsertionBlock())) {
                    builder.buildBranch(mergeBlock);
                }
            }

            // 合并块
            builder.positionAfter(mergeBlock);
        } else if (ctx.BREAK() != null) {
            if (loopStack.isEmpty()) {
                throw new RuntimeException("Break statement outside loop");
            }
            builder.buildBranch(loopStack.peek().afterBlock);
            return null;

        } else if (ctx.CONTINUE() != null) {
            if (loopStack.isEmpty()) {
                throw new RuntimeException("Continue statement outside loop");
            }
            builder.buildBranch(loopStack.peek().condBlock);

            return null;

        } else if (ctx.RETURN() != null) {
            if (ctx.exp() != null) {
                Value returnValue = visit(ctx.exp());
                builder.buildReturn(Option.of(returnValue));
            } else {
                builder.buildReturn(Option.empty());
            }

            return null;
        } else if (ctx.block() != null) {
            return visit(ctx.block());
        } else if (ctx.lVal() != null) {
            Value lvalue = visit(ctx.lVal());
            Value rvalue = visit(ctx.exp());
            return builder.buildStore(lvalue, rvalue);
        } else if (ctx.exp() != null) {
            return visit(ctx.exp());
        }
        return null;
    }

    // 辅助方法：检查基本块是否有终止指令，避免多余的跳转等
    private boolean hasTerminator(Option<BasicBlock> blockOpt) {
        if (blockOpt.isNone()) {
            return true;
        }
        // 获取基本块当前的插入点位置
        // 如果没有有效的插入点，说明基本块已经有终止指令
        return builder.getInsertionBlock().isNone();
    }


    @Override
    public Value visitBlock(SysYParser.BlockContext ctx) {
        printDebugInfo(ctx);

        // 创建新的作用域
        ValueScope oldScope = currentScope;
        currentScope = new ValueScope(oldScope);

        // 访问块中的语句
        ctx.blockItem().forEach(this::visit);

        // 恢复原作用域
        currentScope = oldScope;
        return null;
    }

    // 辅助方法：检查是否包含return语句
    private boolean hasReturnStmt(SysYParser.StmtContext ctx) {
        return ctx.RETURN() != null;
    }

    // 辅助方法：检查是否是函数的最后一条语句
    private boolean isLastStatement(ParseTree ctx) {
        ParseTree parent = ctx.getParent();
        while (parent != null && !(parent instanceof SysYParser.FuncDefContext)) {
            if (parent instanceof SysYParser.BlockContext) {
                SysYParser.BlockContext block = (SysYParser.BlockContext) parent;
                return block.blockItem().get(block.blockItem().size() - 1).stmt() == ctx;
            }
            parent = parent.getParent();
        }
        return false;
    }

    @Override
    public Value visitCond(SysYParser.CondContext ctx) {
        printDebugInfo(ctx);
        if (ctx.exp() != null) {
            Value val = visit(ctx.exp());
            if (ctx.getParent() instanceof SysYParser.StmtContext
                    && ((SysYParser.StmtContext)ctx.getParent()).IF() != null) {
                return builder.buildIntCompare(
                        IntPredicate.NotEqual,
                        val,
                        i32.getConstant(0, false),
                        Option.of("cond_")
                );
            }
            return val;
        }

        // 先判断是否为AND/OR，实现短路机制
        // 在 visitCond 方法中处理逻辑 OR (||)
        if (ctx.OR() != null) {
            // 创建基本块
            BasicBlock leftTrueBlock = context.newBasicBlock("or_left_true");
            BasicBlock rightBlock = context.newBasicBlock("or_right");
            BasicBlock mergeBlock = context.newBasicBlock("or_merge");

            BasicBlock currentBlock = builder.getInsertionBlock().unwrap();
            Function currentFunction = currentBlock.getFunction().unwrap();
            currentFunction.addBasicBlock(leftTrueBlock);
            currentFunction.addBasicBlock(rightBlock);
            currentFunction.addBasicBlock(mergeBlock);

            // 在 entry 块中分配 orVal 的内存
            //BasicBlock entryBlock = currentFunction.getEntryBlock().unwrap();
            //builder.positionAfter(entryBlock);
//            BasicBlock entryBlock = currentFunction.getBasicBlocks()[0];
//            builder.positionAfter(entryBlock);
            Value orValPtr = builder.buildAlloca(i32, Option.of("or_val"));

            // 初始化 orVal 为 1
            builder.buildStore( orValPtr,i32.getConstant(1, false));

            // 访问左操作数
            //builder.positionAfter(currentBlock);
            Value leftVal = visit(ctx.cond(0));
            Value leftCond = builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    leftVal,
                    i32.getConstant(0, false),
                    Option.of("or_left_cond")
            );

            // 如果左操作数为真，跳转到 leftTrueBlock
            builder.buildConditionalBranch(leftCond, leftTrueBlock, rightBlock);

            // 左操作数为真时，直接跳转到 mergeBlock
            builder.positionAfter(leftTrueBlock);
            builder.buildBranch(mergeBlock);

            // 访问右操作数
            builder.positionAfter(rightBlock);
            Value rightVal = visit(ctx.cond(1));
            Value rightCond = builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    rightVal,
                    i32.getConstant(0, false),
                    Option.of("or_right_cond")
            );
            // 将右操作数的值赋给 orVal
            Value rightCondExt = builder.buildZeroExt(rightCond, i32, Option.of("or_right_cond_ext"));
            builder.buildStore(orValPtr,rightCondExt);
            builder.buildBranch(mergeBlock);

            // 合并块
            builder.positionAfter(mergeBlock);
            Value orVal = builder.buildLoad(orValPtr, Option.of("or_val"));
            return orVal;
        }
        // 处理逻辑 AND (&&) 类似，确保前驱为左为假时的直接块和右操作数块
        else if (ctx.AND() != null) {
            // 创建基本块
            BasicBlock leftFalseBlock = context.newBasicBlock("and_left_false");
            BasicBlock rightBlock = context.newBasicBlock("and_right");
            BasicBlock mergeBlock = context.newBasicBlock("and_merge");

            BasicBlock currentBlock = builder.getInsertionBlock().unwrap();
            Function currentFunction = currentBlock.getFunction().unwrap();
            currentFunction.addBasicBlock(leftFalseBlock);
            currentFunction.addBasicBlock(rightBlock);
            currentFunction.addBasicBlock(mergeBlock);

            // 在 entry 块中分配 andVal 的内存
            //BasicBlock entryBlock = currentFunction.getEntryBlock().unwrap();
           // builder.positionAfter(entryBlock);
//            BasicBlock entryBlock = currentFunction.getBasicBlocks()[0];
//            builder.positionAfter(entryBlock);
            Value andValPtr = builder.buildAlloca(i32, Option.of("and_val"));

            // 初始化 andVal 为 0
            builder.buildStore(andValPtr,i32.getConstant(0, false));

            // 访问左操作数
            //builder.positionAfter(currentBlock);
            Value leftVal = visit(ctx.cond(0));
            Value leftCond = builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    leftVal,
                    i32.getConstant(0, false),
                    Option.of("and_left_cond")
            );

            // 如果左操作数为假，跳转到 leftFalseBlock
            builder.buildConditionalBranch(leftCond, rightBlock, leftFalseBlock);

            // 左操作数为假时，直接跳转到 mergeBlock
            builder.positionAfter(leftFalseBlock);
            builder.buildBranch(mergeBlock);

            // 访问右操作数
            builder.positionAfter(rightBlock);
            Value rightVal = visit(ctx.cond(1));
            Value rightCond = builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    rightVal,
                    i32.getConstant(0, false),
                    Option.of("and_right_cond")
            );
            // 将右操作数的值赋给 andVal
            Value rightCondExt = builder.buildZeroExt(rightCond, i32, Option.of("and_right_cond_ext"));
            builder.buildStore(andValPtr,rightCondExt );
            builder.buildBranch(mergeBlock);

            // 合并块
            builder.positionAfter(mergeBlock);
            Value andVal = builder.buildLoad(andValPtr, Option.of("and_val"));
            return andVal;
        }

        // 对于其他条件运算符，正常处理两个操作数
        Value left = visit(ctx.cond(0));
        Value right = visit(ctx.cond(1));

        // 确保操作数是 i32 类型
        if (!(left.getType().equals(i32))) {
            left = builder.buildZeroExt(left, i32, Option.of("ext_"));
        }
        if (!(right.getType().equals(i32))) {
            right = builder.buildZeroExt(right, i32, Option.of("ext_"));
        }

        Value result;
        if (ctx.LT() != null) {
            result = builder.buildIntCompare(
                    IntPredicate.SignedLessThan,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.GT() != null) {
            result = builder.buildIntCompare(
                    IntPredicate.SignedGreaterThan,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.LE() != null) {
            result = builder.buildIntCompare(
                    IntPredicate.SignedLessEqual,
                    left,
                    right,
                    Option.of("cond_")
            );
        } else if (ctx.GE() != null) {
            result = builder.buildIntCompare(
                    IntPredicate.SignedGreaterEqual,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.EQ() != null) {
            result = builder.buildIntCompare(
                    IntPredicate.Equal,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.NEQ() != null) {
            result = builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else {
            throw new RuntimeException("Unknown conditional operator");
        }

        return builder.buildZeroExt(result, i32, Option.of("cond_"));
    }

    @Override
    public Value visitExp(SysYParser.ExpContext ctx) {


        printDebugInfo(ctx);
        if (ctx.number() != null) {
            String numText = ctx.number().INTEGER_CONST().getText();
            try {
                // 先尝试用 Integer 解析
                int value = Integer.decode(numText);
                return i32.getConstant(value, false);
            } catch (NumberFormatException e) {
                // 如果超出 Integer 范围，尝试用 Long 解析然后转换为 int
                try {
                    long longValue = Long.decode(numText);
                    return i32.getConstant((int)longValue, false);
                } catch (NumberFormatException e2) {
                    throw new RuntimeException("Invalid number format: " + numText);
                }
            }
        } else if (ctx.unaryOp() != null) {
            Value operand = visit(ctx.exp(0));
            if (operand == null) {
                throw new RuntimeException("Invalid operand for unary operation");
            }
            String op = ctx.unaryOp().getText();
            switch (op) {
                case "-":
                    return builder.buildIntSub(
                            i32.getConstant(0, false),
                            operand,
                            WrapSemantics.Unspecified,
                            Option.of("neg")
                    );
                case "!":
                    // 将操作数与0比较，如果相等返回1，否则返回0
                    Value cmp = builder.buildIntCompare(
                            IntPredicate.Equal,
                            operand,
                            i32.getConstant(0, false),
                            Option.of("not_cmp")
                    );
                    // 将 i1 扩展为 i32
                    return builder.buildZeroExt(cmp, i32, Option.of("not_result"));
                case "+":
                    // 一元加号不需要做任何操作
                    return operand;
                default:
                    throw new RuntimeException("Unknown unary operator: " + op);
            }
        } else if (ctx.lVal() != null) {
            return visit(ctx.lVal());
        } else if (ctx.IDENT() != null && ctx.L_PAREN() != null) {  // 函数调用
            String funcName = ctx.IDENT().getText();
            Function function = mod.getFunction(funcName).unwrap();

            Value[] args = new Value[]{};
            if (ctx.funcRParams() != null) {
                var params = ctx.funcRParams().param();
                args = new Value[params.size()];
                for (int i = 0; i < params.size(); i++) {
                    args[i] = visit(params.get(i));
                }
            }

            // 从映射表中获取返回类型
            org.llvm4j.llvm4j.Type returnType = functionReturnTypes.get(funcName);
            if (returnType == null) {
                throw new RuntimeException("Unknown function return type: " + funcName);
            }

            if (returnType.isVoidType()) {
                // void 类型函数调用不需要返回值
                builder.buildCall(function, args, Option.empty());
                return null;
            } else {
                // 非 void 类型函数调用需要返回值
                return builder.buildCall(function, args, Option.of("call_"));
            }
        } else if (ctx.exp().size() == 1) {  // 处理括号
            return visit(ctx.exp(0));
        } else if (ctx.getChildCount() == 3 && ctx.exp().size() == 2) {  // 二元运算
            Value left = visit(ctx.exp(0));
            Value right = visit(ctx.exp(1));

            if (left == null || right == null) {
                throw new RuntimeException("Invalid operands for binary operation");
            }

            String op = ctx.getChild(1).getText();
            switch (op) {
                case "+":
                    return builder.buildIntAdd(left, right,
                            WrapSemantics.Unspecified, Option.of("tmp_"));
                case "-":
                    return builder.buildIntSub(left, right,
                            WrapSemantics.Unspecified, Option.of("tmp_"));
                case "*":
                    return builder.buildIntMul(left, right,
                            WrapSemantics.Unspecified, Option.of("tmp_"));
                case "/":
                    return builder.buildSignedDiv(left, right,
                            false, Option.of("tmp_"));
                case "%":
                    return builder.buildSignedRem(left, right,
                            Option.of("tmp_"));
                default:
                    throw new RuntimeException("Unknown operator: " + op);
            }
        }
        throw new RuntimeException("Unsupported expression type");
    }

    public String generateIR(ParseTree tree) {
        visit(tree);
        return mod.getAsString();  // 返回 IR 字符串
    }

    public Module getMod(ParseTree tree) {
        visit(tree);
        if (mod == null) {
            throw new IllegalStateException("Module is null.");
        }
        System.out.println("Origin IR Module asString: " + mod.getAsString());
        System.out.println("Module ref: " + mod.getRef());
        mod.getGlobalVariable("g1");
        LLVMGetFirstGlobal(mod.getRef());
        return mod;
    }
}