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
    private Map<LLVMValueRef, String> valueToRegister;

    public IRToRISCVConverter(LLVMModuleRef module, String outputFilePath) throws IOException {
        this.module = module;
        this.builder = new AsmBuilder(outputFilePath);
        this.valueToRegister = new HashMap<>();
    }

    public void convert() throws IOException {

        processGlobals();
        printDebugInfo(LLVMGetFirstGlobal(module));
        LLVMValueRef func = LLVMGetFirstFunction(module);
        System.out.println("first func name "+LLVMGetValueName(func).getString());
        processFunctions();
        System.out.println(module);
        printDebugInfo(LLVMGetFirstFunction(module));
        builder.close();
    }

    private void printDebugInfo(LLVMValueRef message) {
        System.out.println("current message: " + message);
    }

    private void processGlobals() throws IOException {
        for (LLVMValueRef global = LLVMGetFirstGlobal(module); global != null; global = LLVMGetNextGlobal(global)) {
            String name = LLVMGetValueName(global).getString();
            if (LLVMIsAGlobalVariable(global) != null) {
                LLVMValueRef initializer = LLVMGetInitializer(global);
                if (LLVMIsAConstantInt(initializer) != null) {
                    long value = LLVMConstIntGetSExtValue(initializer);
                    builder.global(name, value);
                }
            }
        }
    }

    private void processFunctions() throws IOException {
        boolean needStartTextSection = true;
        for (LLVMValueRef func = LLVMGetFirstFunction(module); func != null; func = LLVMGetNextFunction(func)) {
            if (LLVMGetValueName(func).getString().equals("main")) {
                if(needStartTextSection){
                    builder.startTextSection();
                    needStartTextSection = false;
                }
                processMainFunction(func);
            }
        }
    }

    private void processMainFunction(LLVMValueRef func) throws IOException {
        builder.declareGlobal("main");
        builder.label("main");
        builder.addi("sp", "sp", "-64"); // 分配栈帧

        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func); bb != null; bb = LLVMGetNextBasicBlock(bb)) {
            processBasicBlock(bb);
        }

        builder.addi("sp", "sp", "64"); // 释放栈帧
        builder.li("a7", "93");
        builder.ecall();
    }

    private void processBasicBlock(LLVMBasicBlockRef bb) throws IOException {
        String bbName = String.valueOf(LLVMGetBasicBlockName(bb).getString());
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
        String varName = String.valueOf(LLVMGetValueName(inst));
        valueToRegister.put(inst, varName);
    }

    private void processLoad(LLVMValueRef inst) throws IOException {
        LLVMValueRef ptr = LLVMGetOperand(inst, 0);
        String destReg = getOrCreateRegister(inst);
        String src = getValueLocation(ptr);

        if (LLVMIsAGlobalVariable(ptr) != null) {
            builder.la("t0", LLVMGetValueName(ptr).getString());
            builder.lw(destReg, "0(t0)");
        } else {
            builder.lw(destReg, src);
        }
    }

    private void processStore(LLVMValueRef inst) throws IOException {
        LLVMValueRef value = LLVMGetOperand(inst, 0);
        LLVMValueRef ptr = LLVMGetOperand(inst, 1);
        String srcReg = getValueRegister(value);
        String dest = getValueLocation(ptr);

        if (LLVMIsAGlobalVariable(ptr) != null) {
            builder.la("t0", LLVMGetValueName(ptr).getString());
            builder.sw(srcReg, "0(t0)");
        } else {
            builder.sw(srcReg, dest);
        }
    }

    private void processBinaryOp(LLVMValueRef inst, int opcode) throws IOException {
        String op = getOpCodeName(opcode);
        String destReg = getOrCreateRegister(inst);
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);

        String lhsReg = getValueRegister(lhs);
        String rhsReg = getValueRegister(rhs);

        builder.op2(op, destReg, lhsReg, rhsReg);
    }

    private void processReturn(LLVMValueRef inst) throws IOException {
        if (LLVMGetNumOperands(inst) > 0) {
            LLVMValueRef retVal = LLVMGetOperand(inst, 0);
            String retReg = getValueRegister(retVal);
            builder.mv("a0", retReg);
        }
    }

    private String getValueLocation(LLVMValueRef value) {
        return valueToRegister.getOrDefault(value, "");
    }

    private String getValueRegister(LLVMValueRef value) throws IOException {
        if (LLVMIsAConstantInt(value) != null) {
            long constValue = LLVMConstIntGetSExtValue(value);
            String reg = getOrCreateRegister(value);
            builder.li(reg, String.valueOf(constValue));
            return reg;
        }
        return valueToRegister.getOrDefault(value, "");
    }

    private String getOrCreateRegister(LLVMValueRef value) {
        return valueToRegister.computeIfAbsent(value, k -> "t" + valueToRegister.size());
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