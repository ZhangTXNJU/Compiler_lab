import org.bytedeco.llvm.LLVM.*;
import java.nio.ByteBuffer;
import java.util.*;
import static org.bytedeco.llvm.global.LLVM.*;

public class IROptimizer {
    private final LLVMModuleRef module;
    private int debugCounter = 0;

    // CFG: 语句之间的前驱后继关系
    private final Map<LLVMValueRef, Set<LLVMValueRef>> stmtSuccessors = new HashMap<>();
    private final Map<LLVMValueRef, Set<LLVMValueRef>> stmtPredecessors = new HashMap<>();

    // 常量传播数据结构
    private final Map<LLVMValueRef, Map<LLVMValueRef, ConstantValue>> inValues = new HashMap<>();
    private final Map<LLVMValueRef, Map<LLVMValueRef, ConstantValue>> outValues = new HashMap<>();
    private final Queue<LLVMValueRef> workList = new LinkedList<>();

    // 全局常量缓存
    private final Map<LLVMValueRef, ConstantValue> globalConstants = new HashMap<>();

    // 变量使用统计
    private final Map<LLVMValueRef, Integer> variableDefCount = new HashMap<>();
    private final Map<LLVMValueRef, Integer> variableUseCount = new HashMap<>();
    private final Set<LLVMValueRef> allVariables = new HashSet<>();

    // 常量值的表示
    private static class ConstantValue {
        public static final ConstantValue UNDEF = new ConstantValue(Type.UNDEF, 0);
        public static final ConstantValue NAC = new ConstantValue(Type.NAC, 0);

        private enum Type { UNDEF, CONST, NAC }

        private final Type type;
        private final long value;

        private ConstantValue(Type type, long value) {
            this.type = type;
            this.value = value;
        }

        public static ConstantValue createConstant(long value) {
            return new ConstantValue(Type.CONST, value);
        }

        public boolean isUndef() { return type == Type.UNDEF; }
        public boolean isNac() { return type == Type.NAC; }
        public boolean isConstant() { return type == Type.CONST; }
        public long getValue() { return value; }

        public ConstantValue meet(ConstantValue other) {
            if (this.equals(other)) return this;
            if (this.isUndef()) return other;
            if (other.isUndef()) return this;
            return NAC;
        }

        @Override
        public boolean equals(Object obj) {
            if (!(obj instanceof ConstantValue)) return false;
            ConstantValue other = (ConstantValue) obj;
            return this.type == other.type && this.value == other.value;
        }

        @Override
        public String toString() {
            switch (type) {
                case UNDEF: return "UNDEF";
                case NAC: return "NAC";
                case CONST: return "CONST(" + value + ")";
                default: return "UNKNOWN";
            }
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

            // 检查是否是常量全局变量或只被赋值一次的全局变量
            if (LLVMIsGlobalConstant(global) != 0 || !isGlobalVariableModified(global)) {
                LLVMValueRef initializer = LLVMGetInitializer(global);
                if (initializer != null && LLVMIsAConstantInt(initializer) != null) {
                    long constValue = LLVMConstIntGetSExtValue(initializer);
                    globalConstants.put(global, ConstantValue.createConstant(constValue));
                    System.out.println("发现全局常量: " + globalName + " = " + constValue);
                }
            }

            global = LLVMGetNextGlobal(global);
        }

        System.out.println("全局常量分析完成，发现 " + globalConstants.size() + " 个常量");
    }

    private boolean isGlobalVariableModified(LLVMValueRef global) {
        LLVMValueRef function = LLVMGetFirstFunction(module);
        while (function != null) {
            LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
            while (block != null) {
                LLVMValueRef inst = LLVMGetFirstInstruction(block);
                while (inst != null) {
                    if (LLVMGetInstructionOpcode(inst) == LLVMStore) {
                        LLVMValueRef storePointer = LLVMGetOperand(inst, 1);
                        if (pointersEqual(global, storePointer)) {
                            return true;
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

        // 执行未使用变量消除
        unusedVariableEliminationPass();

        // 保存优化后的IR
        LLVMPrintModuleToFile(module, outputPath, (ByteBuffer) null);
        System.out.println("优化完成，结果已保存到: " + outputPath);
    }

    private void constantPropagationPass() {
        System.out.println("\n=== 执行常量传播优化 ===");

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
        // 1. 构建语句级CFG
        buildStatementCFG(function);

        // 2. 收集所有变量
        collectVariables(function);

        // 3. 初始化数据流分析
        initializeDataFlow(function);

        // 4. 执行常量传播数据流分析
        runConstantPropagation(function);

        // 5. 应用优化结果
        applyConstantPropagation(function);

        // 清理临时数据
        clearTemporaryData();
    }

    private void buildStatementCFG(LLVMValueRef function) {
        System.out.println("\n--- 构建语句级控制流图 ---");
        stmtSuccessors.clear();
        stmtPredecessors.clear();

        List<LLVMValueRef> allStatements = new ArrayList<>();

        // 收集所有语句
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                allStatements.add(inst);
                stmtSuccessors.put(inst, new HashSet<>());
                stmtPredecessors.put(inst, new HashSet<>());
                inst = LLVMGetNextInstruction(inst);
            }
            block = LLVMGetNextBasicBlock(block);
        }

        // 建立语句间的前驱后继关系
        for (int i = 0; i < allStatements.size(); i++) {
            LLVMValueRef stmt = allStatements.get(i);

            // 同一基本块内的顺序后继
            if (i + 1 < allStatements.size()) {
                LLVMValueRef nextStmt = allStatements.get(i + 1);
                if (LLVMGetInstructionParent(stmt).address() ==
                        LLVMGetInstructionParent(nextStmt).address()) {
                    stmtSuccessors.get(stmt).add(nextStmt);
                    stmtPredecessors.get(nextStmt).add(stmt);
                }
            }

            // 跨基本块的控制流
            if (isTerminator(stmt)) {
                int numSuccessors = LLVMGetNumSuccessors(stmt);
                for (int j = 0; j < numSuccessors; j++) {
                    LLVMBasicBlockRef succBlock = LLVMGetSuccessor(stmt, j);
                    LLVMValueRef firstInst = LLVMGetFirstInstruction(succBlock);
                    if (firstInst != null) {
                        stmtSuccessors.get(stmt).add(firstInst);
                        stmtPredecessors.get(firstInst).add(stmt);
                    }
                }
            }
        }

        System.out.println("语句级CFG构建完成，共 " + allStatements.size() + " 条语句");
    }

    private boolean isTerminator(LLVMValueRef inst) {
        int opcode = LLVMGetInstructionOpcode(inst);
        // 修正：使用正确的LLVM条件分支常量
        return opcode == LLVMRet || opcode == LLVMBr ||
                opcode == LLVMSwitch || opcode == LLVMUnreachable;
    }

    private void collectVariables(LLVMValueRef function) {
        System.out.println("\n--- 收集变量信息 ---");
        allVariables.clear();

        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                // 收集定义的变量
                if (definesVariable(inst)) {
                    allVariables.add(inst);
                }

                // 收集使用的变量
                int numOperands = LLVMGetNumOperands(inst);
                for (int i = 0; i < numOperands; i++) {
                    LLVMValueRef operand = LLVMGetOperand(inst, i);
                    if (isLocalVariable(operand)) {
                        allVariables.add(operand);
                    }
                }

                inst = LLVMGetNextInstruction(inst);
            }
            block = LLVMGetNextBasicBlock(block);
        }

        System.out.println("收集到 " + allVariables.size() + " 个变量");
    }

    private boolean definesVariable(LLVMValueRef inst) {
        int opcode = LLVMGetInstructionOpcode(inst);
        return opcode == LLVMAlloca || opcode == LLVMLoad || opcode == LLVMAdd ||
                opcode == LLVMSub || opcode == LLVMMul || opcode == LLVMSDiv ||
                opcode == LLVMSRem || opcode == LLVMAnd || opcode == LLVMOr ||
                opcode == LLVMXor;
    }

    private boolean isLocalVariable(LLVMValueRef value) {
        return LLVMIsAInstruction(value) != null && !isGlobalValue(value);
    }

    private void initializeDataFlow(LLVMValueRef function) {
        System.out.println("\n--- 初始化数据流分析 ---");
        inValues.clear();
        outValues.clear();
        workList.clear();

        // 初始化所有语句的in和out值
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                Map<LLVMValueRef, ConstantValue> inMap = new HashMap<>();
                Map<LLVMValueRef, ConstantValue> outMap = new HashMap<>();

                // 为所有变量初始化为UNDEF
                for (LLVMValueRef var : allVariables) {
                    inMap.put(var, ConstantValue.UNDEF);
                    outMap.put(var, ConstantValue.UNDEF);
                }

                inValues.put(inst, inMap);
                outValues.put(inst, outMap);
                workList.add(inst);

                inst = LLVMGetNextInstruction(inst);
            }
            block = LLVMGetNextBasicBlock(block);
        }

        System.out.println("数据流分析初始化完成，工作队列大小: " + workList.size());
    }

    private void runConstantPropagation(LLVMValueRef function) {
        System.out.println("\n--- 执行常量传播数据流分析 ---");
        int iteration = 0;

        while (!workList.isEmpty()) {
            iteration++;
            LLVMValueRef stmt = workList.poll();

            System.out.println("\n第" + iteration + "次迭代，处理语句: " + getInstructionName(stmt));

            // 计算in[stmt]
            computeInValues(stmt);

            // 计算out[stmt] = transfer(stmt, in[stmt])
            Map<LLVMValueRef, ConstantValue> oldOut = new HashMap<>(outValues.get(stmt));
            Map<LLVMValueRef, ConstantValue> newOut = transfer(stmt, inValues.get(stmt));
            outValues.put(stmt, newOut);

            // 检查是否有变化
            if (!mapsEqual(oldOut, newOut)) {
                // 将所有后继语句加入工作队列
                for (LLVMValueRef successor : stmtSuccessors.get(stmt)) {
                    if (!workList.contains(successor)) {
                        workList.add(successor);
                    }
                }
            }
        }

        System.out.println("\n常量传播分析完成，总迭代次数: " + iteration);
    }

    private void computeInValues(LLVMValueRef stmt) {
        Map<LLVMValueRef, ConstantValue> inMap = inValues.get(stmt);

        for (LLVMValueRef var : allVariables) {
            ConstantValue result = ConstantValue.UNDEF;

            // meet所有前驱的out值
            for (LLVMValueRef pred : stmtPredecessors.get(stmt)) {
                ConstantValue predOut = outValues.get(pred).get(var);
                result = result.meet(predOut);
            }

            inMap.put(var, result);
        }
    }

    private Map<LLVMValueRef, ConstantValue> transfer(LLVMValueRef stmt, Map<LLVMValueRef, ConstantValue> inVals) {
        Map<LLVMValueRef, ConstantValue> outVals = new HashMap<>(inVals);

        int opcode = LLVMGetInstructionOpcode(stmt);

        switch (opcode) {
            case LLVMStore:
                handleStoreInstruction(stmt, outVals);
                break;
            case LLVMLoad:
                handleLoadInstruction(stmt, outVals);
                break;
            case LLVMAdd:
            case LLVMSub:
            case LLVMMul:
            case LLVMSDiv:
            case LLVMSRem:
                handleBinaryOperation(stmt, outVals, opcode);
                break;
        }

        return outVals;
    }

    private void handleStoreInstruction(LLVMValueRef store, Map<LLVMValueRef, ConstantValue> vals) {
        LLVMValueRef value = LLVMGetOperand(store, 0);
        LLVMValueRef pointer = LLVMGetOperand(store, 1);

        ConstantValue constVal = getConstantValue(value, vals);

        // 这里需要找到被存储到的变量（alloca指令）
        if (LLVMGetInstructionOpcode(pointer) == LLVMAlloca) {
            vals.put(pointer, constVal);
        }
    }

    private void handleLoadInstruction(LLVMValueRef load, Map<LLVMValueRef, ConstantValue> vals) {
        LLVMValueRef pointer = LLVMGetOperand(load, 0);

        // 检查是否是全局常量
        if (isGlobalValue(pointer)) {
            ConstantValue globalConst = getGlobalConstantValue(pointer);
            if (globalConst != null) {
                vals.put(load, globalConst);
                return;
            }
        }

        // 检查局部变量
        if (vals.containsKey(pointer)) {
            vals.put(load, vals.get(pointer));
        } else {
            vals.put(load, ConstantValue.NAC);
        }
    }

    private void handleBinaryOperation(LLVMValueRef inst, Map<LLVMValueRef, ConstantValue> vals, int opcode) {
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);

        ConstantValue leftVal = getConstantValue(lhs, vals);
        ConstantValue rightVal = getConstantValue(rhs, vals);

        if (leftVal.isNac() || rightVal.isNac()) {
            vals.put(inst, ConstantValue.NAC);
        } else if (leftVal.isUndef() || rightVal.isUndef()) {
            vals.put(inst, ConstantValue.UNDEF);
        } else if (leftVal.isConstant() && rightVal.isConstant()) {
            long result = evaluateBinaryOp(leftVal.getValue(), rightVal.getValue(), opcode);
            vals.put(inst, ConstantValue.createConstant(result));
        } else {
            vals.put(inst, ConstantValue.NAC);
        }
    }

    private ConstantValue getConstantValue(LLVMValueRef value, Map<LLVMValueRef, ConstantValue> vals) {
        // 检查是否是LLVM常量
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

        // 检查局部值
        return vals.getOrDefault(value, ConstantValue.NAC);
    }

    private long evaluateBinaryOp(long left, long right, int opcode) {
        switch (opcode) {
            case LLVMAdd: return left + right;
            case LLVMSub: return left - right;
            case LLVMMul: return left * right;
            case LLVMSDiv: return right != 0 ? left / right : 0;
            case LLVMSRem: return right != 0 ? left % right : 0;
            default: return 0;
        }
    }

    private boolean mapsEqual(Map<LLVMValueRef, ConstantValue> map1, Map<LLVMValueRef, ConstantValue> map2) {
        if (map1.size() != map2.size()) return false;
        for (Map.Entry<LLVMValueRef, ConstantValue> entry : map1.entrySet()) {
            if (!entry.getValue().equals(map2.get(entry.getKey()))) {
                return false;
            }
        }
        return true;
    }

    private void applyConstantPropagation(LLVMValueRef function) {
        System.out.println("\n--- 应用常量传播优化结果 ---");
        List<LLVMValueRef> toReplace = new ArrayList<>();

        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                if (outValues.containsKey(inst)) {
                    ConstantValue constVal = outValues.get(inst).get(inst);
                    if (constVal != null && constVal.isConstant()) {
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
            ConstantValue constVal = outValues.get(inst).get(inst);
            LLVMValueRef constInst = LLVMConstInt(LLVMTypeOf(inst), constVal.getValue(), 0);
            LLVMReplaceAllUsesWith(inst, constInst);
            System.out.println("已替换: " + getInstructionName(inst) + " -> " + constVal.getValue());
        }

        // 删除被替换的指令
        for (LLVMValueRef inst : toReplace) {
            LLVMInstructionEraseFromParent(inst);
        }

        System.out.println("常量传播优化应用完成，共替换了 " + toReplace.size() + " 条指令");
        dumpCurrentIR("After Constant Propagation");
    }

    private void unusedVariableEliminationPass() {
        System.out.println("\n=== 执行未使用变量消除 ===");

        LLVMValueRef function = LLVMGetFirstFunction(module);
        while (function != null) {
            String funcName = LLVMGetValueName(function).getString();
            System.out.println("\n处理函数: " + funcName);

            if (LLVMGetFirstBasicBlock(function) != null) {
                eliminateUnusedVariables(function);
            }

            function = LLVMGetNextFunction(function);
        }

        dumpCurrentIR("After Unused Variable Elimination");
    }

    private void eliminateUnusedVariables(LLVMValueRef function) {
        // 1. 统计变量的定义和使用
        analyzeVariableUsage(function);

        // 2. 识别未使用的变量
        List<LLVMValueRef> unusedVars = identifyUnusedVariables();

        // 3. 消除未使用的变量
        removeUnusedVariables(unusedVars);
    }

//    private void analyzeVariableUsage(LLVMValueRef function) {
//        System.out.println("\n--- 分析变量使用情况 ---");
//        variableDefCount.clear();
//        variableUseCount.clear();
//
//        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
//        while (block != null) {
//            LLVMValueRef inst = LLVMGetFirstInstruction(block);
//            while (inst != null) {
//                // 统计定义
//                if (LLVMGetInstructionOpcode(inst) == LLVMAlloca) {
//                    variableDefCount.put(inst, variableDefCount.getOrDefault(inst, 0) + 1);
//                }
//
//                // 统计使用
//                int numOperands = LLVMGetNumOperands(inst);
//                for (int i = 0; i < numOperands; i++) {
//                    LLVMValueRef operand = LLVMGetOperand(inst, i);
//                    if (LLVMGetInstructionOpcode(operand) == LLVMAlloca) {
//                        variableUseCount.put(operand, variableUseCount.getOrDefault(operand, 0) + 1);
//                    }
//                }
//
//                inst = LLVMGetNextInstruction(inst);
//            }
//            block = LLVMGetNextBasicBlock(block);
//        }
//
//        System.out.println("变量使用分析完成");
//        variableDefCount.forEach((var, count) -> {
//            String varName = getInstructionName(var);
//            int useCount = variableUseCount.getOrDefault(var, 0);
//            System.out.println("  " + varName + " 定义:" + count + " 使用:" + useCount);
//        });
//    }

    private void analyzeVariableUsage(LLVMValueRef function) {
        System.out.println("\n--- 分析变量使用情况 ---");
        variableDefCount.clear();
        variableUseCount.clear();

        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                // 统计定义（alloca指令）
                if (LLVMGetInstructionOpcode(inst) == LLVMAlloca) {
                    variableDefCount.put(inst, variableDefCount.getOrDefault(inst, 0) + 1);
                }

                // 统计使用
                int numOperands = LLVMGetNumOperands(inst);
                for (int i = 0; i < numOperands; i++) {
                    LLVMValueRef operand = LLVMGetOperand(inst, i);
                    // 只有在非store指令中作为操作数时才计算使用
                    if (LLVMGetInstructionOpcode(inst) != LLVMStore || i != 1) {
                        if (LLVMGetInstructionOpcode(operand) == LLVMAlloca) {
                            variableUseCount.put(operand, variableUseCount.getOrDefault(operand, 0) + 1);
                        }
                    }
                }

                inst = LLVMGetNextInstruction(inst);
            }
            block = LLVMGetNextBasicBlock(block);
        }

        System.out.println("变量使用分析完成");
        variableDefCount.forEach((var, count) -> {
            String varName = getInstructionName(var);
            int useCount = variableUseCount.getOrDefault(var, 0);
            System.out.println("  " + varName + " 定义:" + count + " 使用:" + useCount);
        });
    }

    private List<LLVMValueRef> identifyUnusedVariables() {
        System.out.println("\n--- 识别未使用变量 ---");
        List<LLVMValueRef> unusedVars = new ArrayList<>();

        for (Map.Entry<LLVMValueRef, Integer> entry : variableDefCount.entrySet()) {
            LLVMValueRef var = entry.getKey();
            int useCount = variableUseCount.getOrDefault(var, 0);

            // 只有局部变量且未被使用的才消除
            if (useCount == 0 && LLVMGetInstructionOpcode(var) == LLVMAlloca) {
                unusedVars.add(var);
                System.out.println("发现未使用变量: " + getInstructionName(var));
            }
        }

        System.out.println("识别出 " + unusedVars.size() + " 个未使用变量");
        return unusedVars;
    }

    private void removeUnusedVariables(List<LLVMValueRef> unusedVars) {
        System.out.println("\n--- 消除未使用变量 ---");

        // 先收集所有需要删除的store指令
        Map<LLVMValueRef, List<LLVMValueRef>> storesToRemove = new HashMap<>();
        for (LLVMValueRef var : unusedVars) {
            List<LLVMValueRef> stores = collectRelatedStores(var);
            storesToRemove.put(var, stores);
        }

        // 先删除所有store指令
        for (List<LLVMValueRef> stores : storesToRemove.values()) {
            for (LLVMValueRef store : stores) {
                LLVMInstructionEraseFromParent(store);
            }
        }

        // 最后删除alloca指令
        for (LLVMValueRef var : unusedVars) {
            LLVMInstructionEraseFromParent(var);
        }
    }

    private List<LLVMValueRef> collectRelatedStores(LLVMValueRef allocaInst) {
        List<LLVMValueRef> stores = new ArrayList<>();

        // 收集所有相关的store指令
        LLVMUseRef use = LLVMGetFirstUse(allocaInst);
        while (use != null && !use.isNull()) {
            LLVMValueRef user = LLVMGetUser(use);
            if (LLVMGetInstructionOpcode(user) == LLVMStore) {
                LLVMValueRef pointer = LLVMGetOperand(user, 1);
                if (pointersEqual(allocaInst, pointer)) {
                    stores.add(user);
                }
            }
            use = LLVMGetNextUse(use);
        }

        return stores;
    }

    private void removeRelatedStores(LLVMValueRef allocaInst) {
        List<LLVMValueRef> storesToRemove = new ArrayList<>();

        // 修正：正确处理Use链
        LLVMUseRef use = LLVMGetFirstUse(allocaInst);
        while (use != null && !use.isNull()) {
            LLVMValueRef useInst = LLVMGetUser(use);
            if (LLVMGetInstructionOpcode(useInst) == LLVMStore) {
                LLVMValueRef storePointer = LLVMGetOperand(useInst, 1);
                if (pointersEqual(allocaInst, storePointer)) {
                    storesToRemove.add(useInst);
                }
            }
            use = LLVMGetNextUse(use);
        }

        // 删除相关的store指令
        for (LLVMValueRef store : storesToRemove) {
            LLVMInstructionEraseFromParent(store);
        }
    }

    // 辅助方法
    private boolean isGlobalValue(LLVMValueRef value) {
        return LLVMIsAGlobalVariable(value) != null || LLVMIsAGlobalAlias(value) != null;
    }

    private ConstantValue getGlobalConstantValue(LLVMValueRef global) {
        return globalConstants.get(global);
    }

    private boolean pointersEqual(LLVMValueRef ptr1, LLVMValueRef ptr2) {
        return ptr1.address() == ptr2.address();
    }

    private String getInstructionName(LLVMValueRef inst) {
        String instStr = LLVMPrintValueToString(inst).getString();
        return instStr.length() > 50 ? instStr.substring(0, 50) + "..." : instStr;
    }

    private void clearTemporaryData() {
        stmtSuccessors.clear();
        stmtPredecessors.clear();
        inValues.clear();
        outValues.clear();
        workList.clear();
        variableDefCount.clear();
        variableUseCount.clear();
        allVariables.clear();
    }
}