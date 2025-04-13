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
        ctx.funcDef().forEach(this::visit);
        return null;
    }

    @Override
    public Value visitFuncDef(SysYParser.FuncDefContext ctx) {
        if (ctx.IDENT().getText().equals("main")) {
            var mainFunc = mod.addFunction("main",
                    context.getFunctionType(i32, new org.llvm4j.llvm4j.Type[]{}, false));

            var entryBlock = context.newBasicBlock("mainEntry");
            mainFunc.addBasicBlock(entryBlock);
            builder.positionAfter(entryBlock);

            visit(ctx.block());
            return mainFunc;
        }
        return null;
    }

    @Override
    public Value visitBlock(SysYParser.BlockContext ctx) {
        ctx.blockItem().forEach(this::visit);
        return null;
    }

    @Override
    public Value visitStmt(SysYParser.StmtContext ctx) {
        if (ctx.RETURN() != null) {
            if (ctx.exp() != null) {
                Value returnValue = visit(ctx.exp());
                builder.buildReturn(Option.of(returnValue));
            }
        }
        return null;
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
        } else if (ctx.exp().size() == 1) {  // Handling parentheses
            return visit(ctx.exp(0));
        } else if (ctx.getChildCount() == 3 && ctx.exp().size() == 2) {
            Value left = visit(ctx.exp(0));
            Value right = visit(ctx.exp(1));

            if (left == null || right == null) {
                throw new RuntimeException("Invalid operands for binary operation");
            }

            String op = ctx.getChild(1).getText();
            switch (op) {
                case "+":
                    return builder.buildIntAdd(left, right,
                            WrapSemantics.Unspecified, Option.of("add"));
                case "-":
                    return builder.buildIntSub(left, right,
                            WrapSemantics.Unspecified, Option.of("sub"));
                case "*":
                    return builder.buildIntMul(left, right,
                            WrapSemantics.Unspecified, Option.of("mul"));
                case "/":
                    return builder.buildSignedDiv(left, right,
                            false, Option.of("div"));
                case "%":
                    return builder.buildSignedRem(left, right,
                            Option.of("rem"));
                default:
                    throw new RuntimeException("Unknown operator: " + op);
            }
        }
        throw new RuntimeException("Unsupported expression type");
    }
}