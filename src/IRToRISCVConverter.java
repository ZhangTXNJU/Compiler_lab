import org.bytedeco.llvm.LLVM.LLVMBasicBlockRef;
import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.bytedeco.llvm.LLVM.LLVMValueRef;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import static org.bytedeco.llvm.global.LLVM.*;

public class IRToRISCVConverter {
    private LLVMModuleRef module;
    private AsmBuilder builder;
    private Map<LLVMValueRef, String> valueToStackLocation; // 变量到栈位置的映射
    private int stackOffset = 0;
    private int maxStackOffset = 0;

    public IRToRISCVConverter(LLVMModuleRef module, String outputFilePath) throws IOException {
        this.module = module;
        this.builder = new AsmBuilder(outputFilePath);
        this.valueToStackLocation = new HashMap<>();
    }

    public void convert() throws IOException {
        processGlobals();
        processFunctions();
        builder.close();
    }

    private void processGlobals() throws IOException {
        for (LLVMValueRef global = LLVMGetFirstGlobal(module); global != null; global = LLVMGetNextGlobal(global)) {
            String name = LLVMGetValueName(global).getString();
            if (LLVMIsAGlobalVariable(global) != null) {
                LLVMValueRef initializer = LLVMGetInitializer(global);
                if (initializer != null) {
                    if (LLVMIsAConstantInt(initializer) != null) {
                        long value = LLVMConstIntGetSExtValue(initializer);
                        builder.global(name, value);
                    }
                } else {
                    builder.global(name, 0); // 未初始化的全局变量默认值为0
                }
            }
        }
    }

    private void processFunctions() throws IOException {
        builder.startTextSection();
        for (LLVMValueRef func = LLVMGetFirstFunction(module); func != null; func = LLVMGetNextFunction(func)) {
            if (LLVMGetValueName(func).getString().equals("main")) {
                processMainFunction(func);
            }
        }
    }

    private void processMainFunction(LLVMValueRef func) throws IOException {
        builder.declareGlobal("main");
        builder.label("main");

        // 计算栈帧大小（16字节对齐）
        int stackFrameSize = ((maxStackOffset + 15) / 16) * 16;
        builder.addi("sp", "sp", "-" + stackFrameSize); // 分配栈帧

        // 重置栈偏移，用于局部变量分配
        stackOffset = -4;

        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func); bb != null; bb = LLVMGetNextBasicBlock(bb)) {
            processBasicBlock(bb);
        }

        builder.addi("sp", "sp", String.valueOf(stackFrameSize)); // 释放栈帧
        builder.li("a7", "93");
        builder.ecall();
    }

    private void processBasicBlock(LLVMBasicBlockRef bb) throws IOException {
        String bbName = LLVMGetBasicBlockName(bb).getString();
        if (!bbName.isEmpty()) {
            builder.label(bbName);
        }

        for (LLVMValueRef inst = LLVMGetFirstInstruction(bb); inst != null; inst = LLVMGetNextInstruction(inst)) {
            processInstruction(inst);
        }
    }

    private void processInstruction(LLVMValueRef inst) throws IOException {
        int opcode = LLVMGetInstructionOpcode(inst);
        switch (opcode) {
            case LLVMAlloca:
                processAlloca(inst);
                break;
            case LLVMLoad:
                processLoad(inst);
                break;
            case LLVMStore:
                processStore(inst);
                break;
            case LLVMAdd:
            case LLVMSub:
            case LLVMMul:
            case LLVMSDiv:
                processBinaryOp(inst, opcode);
                break;
            case LLVMRet:
                processReturn(inst);
                break;
            default:
                // 处理其他指令
                break;
        }
    }

    private void processAlloca(LLVMValueRef inst) {
        // 为局部变量分配栈空间
        String varName = LLVMGetValueName(inst).getString();
        stackOffset -= 4; // 每个变量分配4字节（32位整数）
        if (stackOffset < maxStackOffset) {
            maxStackOffset = stackOffset;
        }
        valueToStackLocation.put(inst, stackOffset + "(sp)");
    }

    private void processLoad(LLVMValueRef inst) throws IOException {
        LLVMValueRef ptr = LLVMGetOperand(inst, 0);
        String destReg = "t0"; // 临时使用t0寄存器

        if (LLVMIsAGlobalVariable(ptr) != null) {
            // 加载全局变量
            String globalName = LLVMGetValueName(ptr).getString();
            builder.la("t1", globalName);
            builder.lw(destReg, "0(t1)");
        } else {
            // 加载局部变量
            String stackLocation = valueToStackLocation.get(ptr);
            builder.lw(destReg, stackLocation);
        }

        // 将结果存储回栈上
        String resultLocation = valueToStackLocation.computeIfAbsent(inst, k -> {
            stackOffset -= 4;
            if (stackOffset < maxStackOffset) {
                maxStackOffset = stackOffset;
            }
            return stackOffset + "(sp)";
        });
        builder.sw(destReg, resultLocation);
    }

    private void processStore(LLVMValueRef inst) throws IOException {
        LLVMValueRef value = LLVMGetOperand(inst, 0);
        LLVMValueRef ptr = LLVMGetOperand(inst, 1);

        String valueReg;
        if (LLVMIsAConstantInt(value) != null) {
            long constValue = LLVMConstIntGetSExtValue(value);
            valueReg = "t0";
            builder.li(valueReg, String.valueOf(constValue));
        } else {
            // 从栈中加载值
            String valueLocation = valueToStackLocation.get(value);
            valueReg = "t0";
            builder.lw(valueReg, valueLocation);
        }

        if (LLVMIsAGlobalVariable(ptr) != null) {
            // 存储到全局变量
            String globalName = LLVMGetValueName(ptr).getString();
            builder.la("t1", globalName);
            builder.sw(valueReg, "0(t1)");
        } else {
            // 存储到局部变量
            String stackLocation = valueToStackLocation.get(ptr);
            builder.sw(valueReg, stackLocation);
        }
    }

    private void processBinaryOp(LLVMValueRef inst, int opcode) throws IOException {
        String op = getOpCodeName(opcode);
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);

        String lhsReg = "t0";
        String rhsReg = "t1";

        // 加载左操作数
        if (LLVMIsAConstantInt(lhs) != null) {
            long constValue = LLVMConstIntGetSExtValue(lhs);
            builder.li(lhsReg, String.valueOf(constValue));
        } else {
            String lhsLocation = valueToStackLocation.get(lhs);
            builder.lw(lhsReg, lhsLocation);
        }

        // 加载右操作数
        if (LLVMIsAConstantInt(rhs) != null) {
            long constValue = LLVMConstIntGetSExtValue(rhs);
            builder.li(rhsReg, String.valueOf(constValue));
        } else {
            String rhsLocation = valueToStackLocation.get(rhs);
            builder.lw(rhsReg, rhsLocation);
        }

        // 执行运算
        builder.op2(op, lhsReg, lhsReg, rhsReg);

        // 将结果存储回栈上
        String resultLocation = valueToStackLocation.computeIfAbsent(inst, k -> {
            stackOffset -= 4;
            if (stackOffset < maxStackOffset) {
                maxStackOffset = stackOffset;
            }
            return stackOffset + "(sp)";
        });
        builder.sw(lhsReg, resultLocation);
    }

    private void processReturn(LLVMValueRef inst) throws IOException {
        if (LLVMGetNumOperands(inst) > 0) {
            LLVMValueRef retVal = LLVMGetOperand(inst, 0);
            String retReg = getValueRegister(retVal); // 使用处理常量的逻辑
            builder.mv("a0", retReg); // 将结果移动到 a0
        } else {
            // 处理无返回值的情况（可选）
            builder.li("a0", "0"); // 默认返回0
        }
    }

    private String getValueRegister(LLVMValueRef value) throws IOException {
        if (LLVMIsAConstantInt(value) != null) {
            long constValue = LLVMConstIntGetSExtValue(value);
            String reg = "t0"; // 直接使用固定寄存器 t0 存储常量
            builder.li(reg, String.valueOf(constValue)); // 生成 li 指令
            return reg;
        }
        // 处理非常量的情况，使用正确的映射表
        return valueToStackLocation.getOrDefault(value, "");
    }

    private String getOpCodeName(int opcode) {
        switch (opcode) {
            case LLVMAdd: return "add";
            case LLVMSub: return "sub";
            case LLVMMul: return "mul";
            case LLVMSDiv: return "div";
            default: return "";
        }
    }
}

