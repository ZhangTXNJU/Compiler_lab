import org.bytedeco.llvm.LLVM.*;
import java.nio.ByteBuffer;
import java.util.*;
import static org.bytedeco.llvm.global.LLVM.*;

public class IROptimizer {
    private final LLVMModuleRef module;
    private int debugCounter = 0;

    // CFG: 基本块之间的前驱后继关系
    private final Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> blockSuccessors = new HashMap<>();
    private final Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> blockPredecessors = new HashMap<>();

    // 常量传播数据结构
    private final Map<LLVMValueRef, ConstantValue> constantValues = new HashMap<>();
    private final Queue<LLVMBasicBlockRef> workList = new LinkedList<>();

    // 全局常量缓存
    private final Map<LLVMValueRef, ConstantValue> globalConstants = new HashMap<>();

    // 常量值的表示
    private static class ConstantValue {
        public static final ConstantValue TOP = new ConstantValue(true, false, 0);
        public static final ConstantValue BOTTOM = new ConstantValue(false, true, 0);

        private final boolean isTop;
        private final boolean isBottom;
        private final long value;

        private ConstantValue(boolean isTop, boolean isBottom, long value) {
            this.isTop = isTop;
            this.isBottom = isBottom;
            this.value = value;
        }

        public static ConstantValue createConstant(long value) {
            return new ConstantValue(false, false, value);
        }

        public boolean isTop() { return isTop; }
        public boolean isBottom() { return isBottom; }
        public boolean isConstant() { return !isTop && !isBottom; }
        public long getValue() { return value; }

        public ConstantValue meet(ConstantValue other) {
            if (this.isTop()) return other;
            if (other.isTop()) return this;
            if (this.isBottom() || other.isBottom()) return BOTTOM;
            if (this.isConstant() && other.isConstant()) {
                return this.value == other.value ? this : BOTTOM;
            }
            return BOTTOM;
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof ConstantValue)) return false;
            ConstantValue other = (ConstantValue) obj;
            return this.isTop == other.isTop &&
                    this.isBottom == other.isBottom &&
                    this.value == other.value;
        }

        @Override
        public String toString() {
            if (isTop) return "⊤";
            if (isBottom) return "⊥";
            return String.valueOf(value);
        }
    }

    public IROptimizer(LLVMModuleRef moduleRef) {
        LLVMInitializeCore(LLVMGetGlobalPassRegistry());
        LLVMLinkInMCJIT();
        LLVMInitializeNativeAsmPrinter();
        LLVMInitializeNativeAsmParser();
        LLVMInitializeNativeTarget();
        this.module = moduleRef;

        // 分析全局常量
        analyzeGlobalConstants();
    }

    private void analyzeGlobalConstants() {
        System.out.println("\n=== 分析全局常量 ===");
        globalConstants.clear();

        LLVMValueRef global = LLVMGetFirstGlobal(module);
        while (global != null) {
            String globalName = LLVMGetValueName(global).getString();

            // 检查是否是常量全局变量
            if (LLVMIsGlobalConstant(global) != 0) {
                LLVMValueRef initializer = LLVMGetInitializer(global);
                if (initializer != null && LLVMIsAConstantInt(initializer) != null) {
                    long constValue = LLVMConstIntGetSExtValue(initializer);
                    globalConstants.put(global, ConstantValue.createConstant(constValue));
                    System.out.println("发现全局常量: " + globalName + " = " + constValue);
                }
            } else {
                // 即使不是常量，如果有常量初始化器，也可以在某些情况下优化
                LLVMValueRef initializer = LLVMGetInitializer(global);
                if (initializer != null && LLVMIsAConstantInt(initializer) != null) {
                    long constValue = LLVMConstIntGetSExtValue(initializer);
                    // 检查全局变量是否在程序中被修改
                    if (!isGlobalVariableModified(global)) {
                        globalConstants.put(global, ConstantValue.createConstant(constValue));
                        System.out.println("发现未修改的全局变量（可作为常量）: " + globalName + " = " + constValue);
                    }
                }
            }

            global = LLVMGetNextGlobal(global);
        }

        System.out.println("全局常量分析完成，发现 " + globalConstants.size() + " 个常量");
    }

    private boolean isGlobalVariableModified(LLVMValueRef global) {
        // 简单的启发式：检查是否有store指令写入该全局变量
        LLVMValueRef function = LLVMGetFirstFunction(module);
        while (function != null) {
            LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
            while (block != null) {
                LLVMValueRef inst = LLVMGetFirstInstruction(block);
                while (inst != null) {
                    if (LLVMGetInstructionOpcode(inst) == LLVMStore) {
                        LLVMValueRef storePointer = LLVMGetOperand(inst, 1);
                        if (pointersEqual(global, storePointer)) {
                            return true; // 发现对该全局变量的写入
                        }
                    }
                    inst = LLVMGetNextInstruction(inst);
                }
                block = LLVMGetNextBasicBlock(block);
            }
            function = LLVMGetNextFunction(function);
        }
        return false;
    }

    private void dumpCurrentIR(String message) {
        System.out.println("\n=== Debug Output #" + (++debugCounter) + ": " + message + " ===");
        String ir = LLVMPrintModuleToString(module).getString();
        System.out.println(ir);
        System.out.println("=== End Debug Output #" + debugCounter + " ===\n");
    }

    public void optimize(String outputPath) {
        System.out.println("\n=== 开始IR优化 ===");
        dumpCurrentIR("Initial IR");

        // 执行常量传播优化
        constantPropagationPass();

        // 保存优化后的IR
        LLVMPrintModuleToFile(module, outputPath, (ByteBuffer) null);
        System.out.println("优化完成，结果已保存到: " + outputPath);
    }

    private void constantPropagationPass() {
        System.out.println("\n=== 执行常量传播优化 ===");

        // 遍历所有函数
        LLVMValueRef function = LLVMGetFirstFunction(module);
        while (function != null) {
            String funcName = LLVMGetValueName(function).getString();
            System.out.println("\n处理函数: " + funcName);

            if (LLVMGetFirstBasicBlock(function) != null) {
                processFunction(function);
            }

            function = LLVMGetNextFunction(function);
        }
    }

    private void processFunction(LLVMValueRef function) {
        // 1. 构建CFG
        buildCFG(function);

        // 2. 初始化数据流分析
        initializeDataFlow(function);

        // 3. 执行常量传播数据流分析
        runConstantPropagation(function);

        // 4. 应用优化结果
        applyOptimizations(function);

        // 清理临时数据
        clearTemporaryData();
    }

    private void buildCFG(LLVMValueRef function) {
        System.out.println("\n--- 构建控制流图 ---");
        blockSuccessors.clear();
        blockPredecessors.clear();

        // 遍历所有基本块
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            blockSuccessors.put(block, new HashSet<>());
            blockPredecessors.put(block, new HashSet<>());
            block = LLVMGetNextBasicBlock(block);
        }

        // 建立前驱后继关系
        block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            String blockName = LLVMGetBasicBlockName(block).getString();
            System.out.println("处理基本块: " + blockName);

            // 获取终结指令
            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
            if (terminator != null) {
                int numSuccessors = LLVMGetNumSuccessors(terminator);
                System.out.println("  终结指令: " + LLVMPrintValueToString(terminator).getString());
                System.out.println("  后继数量: " + numSuccessors);

                for (int i = 0; i < numSuccessors; i++) {
                    LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
                    if (successor != null) {
                        blockSuccessors.get(block).add(successor);
                        blockPredecessors.get(successor).add(block);

                        String succName = LLVMGetBasicBlockName(successor).getString();
                        System.out.println("    -> " + succName);
                    }
                }
            }
            block = LLVMGetNextBasicBlock(block);
        }

        System.out.println("CFG构建完成");
    }

    private void initializeDataFlow(LLVMValueRef function) {
        System.out.println("\n--- 初始化数据流分析 ---");
        constantValues.clear();
        workList.clear();

        // 初始化所有变量为TOP
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                if (needsTracking(inst)) {
                    constantValues.put(inst, ConstantValue.TOP);
                    System.out.println("初始化变量: " + getInstructionName(inst) + " = ⊤");
                }
                inst = LLVMGetNextInstruction(inst);
            }
            workList.add(block);
            block = LLVMGetNextBasicBlock(block);
        }

        System.out.println("数据流分析初始化完成，工作队列大小: " + workList.size());
    }

    private boolean needsTracking(LLVMValueRef inst) {
        int opcode = LLVMGetInstructionOpcode(inst);
        return opcode == LLVMLoad || opcode == LLVMAdd || opcode == LLVMSub ||
                opcode == LLVMMul || opcode == LLVMSDiv || opcode == LLVMAnd ||
                opcode == LLVMOr || opcode == LLVMXor;
    }

    private void runConstantPropagation(LLVMValueRef function) {
        System.out.println("\n--- 执行常量传播数据流分析 ---");
        int iteration = 0;

        while (!workList.isEmpty()) {
            iteration++;
            LLVMBasicBlockRef block = workList.poll();
            String blockName = LLVMGetBasicBlockName(block).getString();

            System.out.println("\n第" + iteration + "次迭代，处理基本块: " + blockName);

            boolean changed = processBasicBlock(block);

            if (changed) {
                // 将所有后继基本块加入工作队列
                for (LLVMBasicBlockRef successor : blockSuccessors.get(block)) {
                    if (!workList.contains(successor)) {
                        workList.add(successor);
                        String succName = LLVMGetBasicBlockName(successor).getString();
                        System.out.println("  添加后继基本块到工作队列: " + succName);
                    }
                }
            }
        }

        System.out.println("\n常量传播分析完成，总迭代次数: " + iteration);
        dumpConstantValues();
    }

    private boolean processBasicBlock(LLVMBasicBlockRef block) {
        boolean changed = false;

        LLVMValueRef inst = LLVMGetFirstInstruction(block);
        while (inst != null) {
            if (needsTracking(inst)) {
                ConstantValue oldValue = constantValues.get(inst);
                ConstantValue newValue = evaluateInstruction(inst);

                if (!newValue.equals(oldValue)) {
                    constantValues.put(inst, newValue);
                    changed = true;

                    System.out.println("  更新指令: " + getInstructionName(inst) +
                            " 从 " + oldValue + " 到 " + newValue);
                }
            }
            inst = LLVMGetNextInstruction(inst);
        }

        return changed;
    }

    private ConstantValue evaluateInstruction(LLVMValueRef inst) {
        int opcode = LLVMGetInstructionOpcode(inst);

        switch (opcode) {
            case LLVMLoad:
                return evaluateLoad(inst);
            case LLVMAdd:
            case LLVMSub:
            case LLVMMul:
            case LLVMSDiv:
                return evaluateBinaryOp(inst, opcode);
            default:
                return ConstantValue.BOTTOM;
        }
    }

    private ConstantValue evaluateLoad(LLVMValueRef loadInst) {
        LLVMValueRef pointer = LLVMGetOperand(loadInst, 0);

        // 首先检查是否是加载全局常量
        if (isGlobalValue(pointer)) {
            ConstantValue globalConst = getGlobalConstantValue(pointer);
            if (globalConst != null) {
                System.out.println("    Load发现全局常量: " + LLVMGetValueName(pointer).getString() + " = " + globalConst);
                return globalConst;
            }
        }

        // 在当前基本块中向前查找对应的store指令
        LLVMBasicBlockRef currentBlock = LLVMGetInstructionParent(loadInst);
        LLVMValueRef inst = LLVMGetFirstInstruction(currentBlock);
        ConstantValue result = ConstantValue.TOP;

        while (inst != null && inst != loadInst) {
            if (LLVMGetInstructionOpcode(inst) == LLVMStore) {
                LLVMValueRef storePointer = LLVMGetOperand(inst, 1);
                if (pointersEqual(pointer, storePointer)) {
                    LLVMValueRef storedValue = LLVMGetOperand(inst, 0);
                    result = getValueConstant(storedValue);
                    System.out.println("    Load发现对应的Store: " + result);
                }
            }
            inst = LLVMGetNextInstruction(inst);
        }

        // 如果在当前基本块没找到，需要考虑前驱基本块
        if (result.isTop()) {
            result = mergeFromPredecessors(loadInst, pointer);
        }

        return result;
    }

    private boolean isGlobalValue(LLVMValueRef value) {
        // 检查是否是全局变量
        return LLVMIsAGlobalVariable(value) != null || LLVMIsAGlobalAlias(value) != null;
    }

    private ConstantValue getGlobalConstantValue(LLVMValueRef global) {
        return globalConstants.get(global);
    }

    private ConstantValue mergeFromPredecessors(LLVMValueRef loadInst, LLVMValueRef pointer) {
        LLVMBasicBlockRef currentBlock = LLVMGetInstructionParent(loadInst);
        Set<LLVMBasicBlockRef> predecessors = blockPredecessors.get(currentBlock);

        ConstantValue result = ConstantValue.TOP;

        for (LLVMBasicBlockRef pred : predecessors) {
            ConstantValue predValue = findLastStoreInBlock(pred, pointer);
            result = result.meet(predValue);
        }

        return result;
    }

    private ConstantValue findLastStoreInBlock(LLVMBasicBlockRef block, LLVMValueRef pointer) {
        ConstantValue result = ConstantValue.TOP;

        LLVMValueRef inst = LLVMGetFirstInstruction(block);
        while (inst != null) {
            if (LLVMGetInstructionOpcode(inst) == LLVMStore) {
                LLVMValueRef storePointer = LLVMGetOperand(inst, 1);
                if (pointersEqual(pointer, storePointer)) {
                    LLVMValueRef storedValue = LLVMGetOperand(inst, 0);
                    result = getValueConstant(storedValue);
                }
            }
            inst = LLVMGetNextInstruction(inst);
        }

        return result;
    }

    private ConstantValue evaluateBinaryOp(LLVMValueRef inst, int opcode) {
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);

        ConstantValue leftVal = getValueConstant(lhs);
        ConstantValue rightVal = getValueConstant(rhs);

        if (leftVal.isBottom() || rightVal.isBottom()) {
            return ConstantValue.BOTTOM;
        }

        if (leftVal.isTop() || rightVal.isTop()) {
            return ConstantValue.TOP;
        }

        // 两个都是常量，进行计算
        long left = leftVal.getValue();
        long right = rightVal.getValue();

        switch (opcode) {
            case LLVMAdd: return ConstantValue.createConstant(left + right);
            case LLVMSub: return ConstantValue.createConstant(left - right);
            case LLVMMul: return ConstantValue.createConstant(left * right);
            case LLVMSDiv:
                if (right == 0) return ConstantValue.BOTTOM;
                return ConstantValue.createConstant(left / right);
            default: return ConstantValue.BOTTOM;
        }
    }

    private ConstantValue getValueConstant(LLVMValueRef value) {
        // 首先检查是否是LLVM内置常量
        if (LLVMIsAConstantInt(value) != null) {
            return ConstantValue.createConstant(LLVMConstIntGetSExtValue(value));
        }

        // 检查是否是全局常量
        if (isGlobalValue(value)) {
            ConstantValue globalConst = getGlobalConstantValue(value);
            if (globalConst != null) {
                return globalConst;
            }
        }

        // 检查在常量传播分析中的值
        if (constantValues.containsKey(value)) {
            return constantValues.get(value);
        }

        return ConstantValue.BOTTOM;
    }

    private boolean pointersEqual(LLVMValueRef ptr1, LLVMValueRef ptr2) {
        return ptr1.address() == ptr2.address();
    }

    private void applyOptimizations(LLVMValueRef function) {
        System.out.println("\n--- 应用优化结果 ---");
        List<LLVMValueRef> toReplace = new ArrayList<>();

        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                if (constantValues.containsKey(inst)) {
                    ConstantValue constVal = constantValues.get(inst);
                    if (constVal.isConstant()) {
                        toReplace.add(inst);
                        System.out.println("标记替换: " + getInstructionName(inst) + " -> " + constVal.getValue());
                    }
                }
                inst = LLVMGetNextInstruction(inst);
            }
            block = LLVMGetNextBasicBlock(block);
        }

        // 执行替换
        for (LLVMValueRef inst : toReplace) {
            ConstantValue constVal = constantValues.get(inst);
            LLVMValueRef constInst = LLVMConstInt(LLVMTypeOf(inst), constVal.getValue(), 0);
            LLVMReplaceAllUsesWith(inst, constInst);
            System.out.println("已替换: " + getInstructionName(inst) + " -> " + constVal.getValue());
        }

        // 删除被替换的指令
        for (LLVMValueRef inst : toReplace) {
            LLVMInstructionEraseFromParent(inst);
        }

        System.out.println("优化应用完成，共替换了 " + toReplace.size() + " 条指令");
        dumpCurrentIR("After Constant Propagation");
    }

    private void dumpConstantValues() {
        System.out.println("\n--- 常量传播结果 ---");
        System.out.println("全局常量:");
        globalConstants.forEach((global, value) -> {
            String globalName = LLVMGetValueName(global).getString();
            System.out.println("  " + globalName + " = " + value);
        });

        System.out.println("局部常量:");
        constantValues.forEach((inst, value) -> {
            System.out.println("  " + getInstructionName(inst) + " = " + value);
        });
    }

    private String getInstructionName(LLVMValueRef inst) {
        String instStr = LLVMPrintValueToString(inst).getString();
        return instStr.length() > 50 ? instStr.substring(0, 50) + "..." : instStr;
    }

    private void clearTemporaryData() {
        blockSuccessors.clear();
        blockPredecessors.clear();
        constantValues.clear();
        workList.clear();
        // 注意：不清理globalConstants，因为它们在整个优化过程中都需要
    }
}