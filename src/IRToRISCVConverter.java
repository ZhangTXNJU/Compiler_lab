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
        // 先处理数据段
        builder.startDataSection();
        processGlobals();

        // 再处理代码段
        builder.startTextSection();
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
        // 先重置栈偏移，遍历所有指令来计算最大栈使用
        stackOffset = 0;
        maxStackOffset = 0;

        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func); bb != null; bb = LLVMGetNextBasicBlock(bb)) {
            for (LLVMValueRef inst = LLVMGetFirstInstruction(bb); inst != null; inst = LLVMGetNextInstruction(inst)) {
                // 只计算alloca指令的栈使用
                if (LLVMGetInstructionOpcode(inst) == LLVMAlloca) {
                    stackOffset -= 4;
                    if (stackOffset < maxStackOffset) {
                        maxStackOffset = stackOffset;
                    }
                }
            }
        }

        // 计算实际栈帧大小（16字节对齐）
        int stackFrameSize = ((-maxStackOffset + 15) / 16) * 16;
        builder.addi("sp", "sp", "-" + stackFrameSize); // 分配栈帧

        // 重置栈偏移，用于实际指令处理
        stackOffset = -4;
        valueToStackLocation.clear(); // 清空之前的映射

        // 处理所有基本块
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
            String retLocation = valueToStackLocation.get(retVal);

            // 修复：先加载返回值到寄存器，再移动到a0
            if (retLocation != null) {
                builder.lw("t0", retLocation);
                builder.mv("a0", "t0");
            } else {
                // 如果没有栈位置（可能是常量），使用getValueRegister
                String retReg = getValueRegister(retVal);
                builder.mv("a0", retReg);
            }
        } else {
            builder.li("a0", "0"); // 默认返回0
        }
    }

    private String getValueRegister(LLVMValueRef value) throws IOException {
        if (LLVMIsAConstantInt(value) != null) {
            long constValue = LLVMConstIntGetSExtValue(value);
            String reg = "t0";
            builder.li(reg, String.valueOf(constValue));
            return reg;
        }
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
