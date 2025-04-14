import org.llvm4j.llvm4j.*;
import org.llvm4j.llvm4j.Module;
import org.llvm4j.optional.Option;
import org.llvm4j.optional.Result;

import java.io.File;
import java.util.HashMap;
import java.util.Map;

public class IRGenerator extends SysYParserBaseVisitor<Value> implements AutoCloseable {
    private final Context context;
    private final IRBuilder builder;
    private final Module mod;
    private final IntegerType i32;
    private final File outputFile;

    private final Map<String, Value> globalVars = new HashMap<>();
    private final Map<String, Value> localVars = new HashMap<>();

    @Override
    public Value visitDecl(SysYParser.DeclContext ctx) {
        return visit(ctx.varDecl());
    }

    @Override
    public Value visitVarDecl(SysYParser.VarDeclContext ctx) {
        ctx.varDef().forEach(this::visit);
        return null;
    }

    @Override
    public Value visitVarDef(SysYParser.VarDefContext ctx) {
        String varName = ctx.IDENT().getText();
        Value value;

        // 检查是否在函数内部
        boolean isGlobal = builder.getInsertionBlock().isNone();

        if (isGlobal) {
            // 全局变量声明
            Option<AddressSpace> addressSpace = Option.empty();
            Result<GlobalVariable, AssertionError> result =
                    mod.addGlobalVariable(varName, i32, addressSpace);

            try {
                GlobalVariable globalVar = result.unwrap();
                value = globalVar;

                if (ctx.ASSIGN() != null) {
                    Value initVal = visit(ctx.initVal());
                    if (initVal instanceof Constant) {
                        globalVar.setInitializer((Constant)initVal);
                    }
                } else {
                    globalVar.setInitializer(i32.getConstantNull());
                }
                globalVars.put(varName, value);
            } catch (AssertionError e) {
                throw new RuntimeException("Failed to create global variable: " + varName, e);
            }
        } else {
            // 局部变量声明
            value = builder.buildAlloca(i32, Option.of(varName));
            if (ctx.ASSIGN() != null) {
                Value initVal = visit(ctx.initVal());
                builder.buildStore(value, initVal);
            }
            localVars.put(varName, value);
        }
        return value;
    }

    @Override
    public Value visitLVal(SysYParser.LValContext ctx) {
        String varName = ctx.IDENT().getText();
        Value ptr = localVars.getOrDefault(varName, globalVars.get(varName));

        if (ptr == null) {
            throw new RuntimeException("Undefined variable: " + varName);
        }

        if (!builder.getInsertionBlock().isNone()) {
            return builder.buildLoad(ptr, Option.of(varName));
        }
        return ptr;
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
        visit(ctx.compUnit());
        mod.dump(Option.of(outputFile));
        return null;
    }

    @Override
    public Value visitCompUnit(SysYParser.CompUnitContext ctx) {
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

//
@Override
public Value visitFuncDef(SysYParser.FuncDefContext ctx) {
    String funcName = ctx.IDENT().getText();

    // 确定返回类型
    Type returnSysYType = ctx.funcType().INT() != null ? IntType.getInstance() : VoidType.getInstance();
    org.llvm4j.llvm4j.Type returnLLVMType = returnSysYType instanceof IntType ?
            i32 : context.getVoidType();

    // 处理参数类型
    java.util.List<org.llvm4j.llvm4j.Type> paramLLVMTypes = new java.util.ArrayList<>();
    java.util.List<Type> paramSysYTypes = new java.util.ArrayList<>();

    if (ctx.funcFParams() != null) {
        for (SysYParser.FuncFParamContext param : ctx.funcFParams().funcFParam()) {
            paramLLVMTypes.add(i32);
            paramSysYTypes.add(IntType.getInstance());
        }
    }

    // 创建函数类型和函数
    var funcType = context.getFunctionType(
            returnLLVMType,
            paramLLVMTypes.toArray(new org.llvm4j.llvm4j.Type[0]),
            false
    );
    var function = mod.addFunction(funcName, funcType);

    // 创建入口基本块
    BasicBlock entryBlock = context.newBasicBlock("entry");
    function.addBasicBlock(entryBlock);
    builder.positionAfter(entryBlock);  // 使用positionAtEnd而不是positionAfter

    // 处理参数
    if (ctx.funcFParams() != null) {
        var params = ctx.funcFParams().funcFParam();
        var funcParams = function.getParameters();
        for (int i = 0; i < params.size(); i++) {
            String paramName = params.get(i).IDENT().getText();
            Value paramAlloc = builder.buildAlloca(i32, Option.of(paramName));
            builder.buildStore(paramAlloc, funcParams[i]);
            localVars.put(paramName, paramAlloc);
        }
    }

    // 访问函数体
    visit(ctx.block());

//    if (returnSysYType instanceof VoidType) {
//        builder.buildReturn(Option.empty());
//    } else {
//        builder.buildReturn(Option.of(i32.getConstant(0, false)));
//    }

    // 清理局部变量
    localVars.clear();
    return function;
}

    @Override
    public Value visitStmt(SysYParser.StmtContext ctx) {
        if (ctx.RETURN() != null) {
            if (ctx.exp() != null) {
                Value returnValue = visit(ctx.exp());
                return builder.buildReturn(Option.of(returnValue));
            } else {
                return builder.buildReturn(Option.empty());
            }
        } else if (ctx.IF() != null) {
            // 创建基本块
            BasicBlock ifTrue = context.newBasicBlock("if.then");
            BasicBlock ifFalse = ctx.ELSE() != null ? context.newBasicBlock("if.else") : null;
            BasicBlock ifEnd = context.newBasicBlock("if.end");

            // 确保当前基本块以条件分支结束
            Value condition = visit(ctx.cond());
            builder.buildConditionalBranch(condition, ifTrue,
                    ifFalse != null ? ifFalse : ifEnd);

            // 处理then分支
            builder.positionAfter(ifTrue);
            visit(ctx.stmt(0));
            if (builder.getInsertionBlock().isSome()) {
                builder.buildBranch(ifEnd);
            }

            // 处理else分支（如果存在）
            if (ctx.ELSE() != null) {
                builder.positionAfter(ifFalse);
                visit(ctx.stmt(1));
                if (builder.getInsertionBlock().isSome()) {
                    builder.buildBranch(ifEnd);
                }
            }

            // 继续在ifEnd块中生成代码
            builder.positionAfter(ifEnd);
            return null;
        }
        return super.visitStmt(ctx);
    }

    @Override
    public Value visitBlock(SysYParser.BlockContext ctx) {
        ctx.blockItem().forEach(this::visit);
        return null;
    }

    @Override
    public Value visitCond(SysYParser.CondContext ctx) {
        if (ctx.exp() != null) {
            Value val = visit(ctx.exp());
            // 比较是否不等于0
            return builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    val,
                    i32.getConstant(0, false),
                    Option.of("cond_")
            );
        }

        Value left = visit(ctx.cond(0));
        Value right = visit(ctx.cond(1));

        if (ctx.LT() != null) {
            return builder.buildIntCompare(
                    IntPredicate.SignedLessThan,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.GT() != null) {
            return builder.buildIntCompare(
                    IntPredicate.SignedGreaterThan,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.LE() != null) {
            return builder.buildIntCompare(
                    IntPredicate.SignedLessEqual,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.GE() != null) {
            return builder.buildIntCompare(
                    IntPredicate.SignedGreaterEqual,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.EQ() != null) {
            return builder.buildIntCompare(
                    IntPredicate.Equal,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.NEQ() != null) {
            return builder.buildIntCompare(
                    IntPredicate.NotEqual,
                    left,
                    right,
                    Option.of("cmp_")
            );
        } else if (ctx.AND() != null) {
            return builder.buildLogicalAnd(left, right, Option.of("and_"));
        } else if (ctx.OR() != null) {
            return builder.buildLogicalOr(left, right, Option.of("or_"));
        }

        throw new RuntimeException("Unknown conditional operator");
    }

    @Override
    public Value visitExp(SysYParser.ExpContext ctx) {
        if (ctx.number() != null) {
            int value = Integer.decode(ctx.number().INTEGER_CONST().getText());
            return i32.getConstant(value, false);
        } else if (ctx.unaryOp() != null) {
            Value operand = visit(ctx.exp(0));
            if (operand == null) {
                throw new RuntimeException("Invalid operand for unary operation");
            }
            String op = ctx.unaryOp().getText();
            if (op.equals("-")) {
                return builder.buildIntSub(
                        i32.getConstant(0, false),
                        operand,
                        WrapSemantics.Unspecified,
                        Option.of("neg")
                );
            }
            return operand;
        } else if (ctx.lVal() != null) {
            return visit(ctx.lVal());
        } else if (ctx.IDENT() != null && ctx.L_PAREN() != null) {  // 函数调用
            String funcName = ctx.IDENT().getText();
            Function function = mod.getFunction(funcName)
                    .unwrap();

            Value[] args = new Value[]{};
            if (ctx.funcRParams() != null) {
                var params = ctx.funcRParams().param();
                args = new Value[params.size()];
                for (int i = 0; i < params.size(); i++) {
                    args[i] = visit(params.get(i));
                }
            }

            return builder.buildCall(function, args, Option.of("call_"));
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

}