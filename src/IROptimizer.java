import org.bytedeco.javacpp.SizeTPointer;
import org.bytedeco.llvm.LLVM.*;
import java.nio.ByteBuffer;
import java.util.*;
import static org.bytedeco.llvm.global.LLVM.*;
import org.bytedeco.javacpp.BytePointer;
import org.bytedeco.llvm.global.LLVM;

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
//    private final Map<LLVMValueRef, Set<LLVMBasicBlockRef>> globalVarModifiedInBlocks = new HashMap<>();
//    private final Map<LLVMValueRef, LLVMValueRef> globalVarInitialValues = new HashMap<>();


    // 变量使用统计
    private final Map<LLVMValueRef, Integer> variableDefCount = new HashMap<>();
    private final Map<LLVMValueRef, Integer> variableUseCount = new HashMap<>();
    private final Set<LLVMValueRef> allVariables = new HashSet<>();

    private String lastIRString = null;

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

    private boolean checkIRChanged() {
        //判断IR是否发生变化
        String currentIR = LLVMPrintModuleToString(module).getString();

        if (lastIRString == null) {
            lastIRString = currentIR;
            return true;
        }

        boolean changed = !currentIR.equals(lastIRString);
        lastIRString = currentIR;

        if (changed) {
            System.out.println("检测到IR发生变化");
        } else {
            System.out.println("IR未发生变化，优化已达到不动点");
        }

        return changed;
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
        //collectGlobalVariableInitialValues();
    }

//    private void collectGlobalVariableInitialValues() {
//        System.out.println("\n=== 收集全局变量初始值 ===");
//        globalVarInitialValues.clear();
//        globalVarModifiedInBlocks.clear();
//
//        LLVMValueRef global = LLVMGetFirstGlobal(module);
//        while (global != null) {
//            String globalName = LLVMGetValueName(global).getString();
//            LLVMValueRef initializer = LLVMGetInitializer(global);
//
//            if (initializer != null && LLVMIsAConstantInt(initializer) != null) {
//                globalVarInitialValues.put(global, initializer);
//                globalVarModifiedInBlocks.put(global, new HashSet<>());
//                System.out.println("全局变量: " + globalName + " 初始值: " + LLVMConstIntGetSExtValue(initializer));
//            }
//
//            global = LLVMGetNextGlobal(global);
//        }
//    }
//
//    private boolean isGlobalVariableModifiedBefore(LLVMValueRef global, LLVMBasicBlockRef currentBlock, Set<LLVMBasicBlockRef> visited) {
//        if (visited.contains(currentBlock)) {
//            return false;
//        }
//        visited.add(currentBlock);
//
//        // 检查当前块是否修改了全局变量
//        if (globalVarModifiedInBlocks.get(global).contains(currentBlock)) {
//            return true;
//        }
//
//        // 获取并检查所有前驱块
//        LLVMValueRef terminator = LLVMGetFirstInstruction(currentBlock);
//        while (terminator != null && !terminator.isNull()) {
//            if (LLVMIsAPHINode(terminator) != null) {
//                // 通过PHI节点获取前驱块
//                int numIncoming = LLVMCountIncoming(terminator);
//                for (int i = 0; i < numIncoming; i++) {
//                    LLVMBasicBlockRef predBlock = LLVMGetIncomingBlock(terminator, i);
//                    if (isGlobalVariableModifiedBefore(global, predBlock, visited)) {
//                        return true;
//                    }
//                }
//            }
//            terminator = LLVMGetNextInstruction(terminator);
//        }
//
//        // 获取基本块的前驱
//        LLVMValueRef predValue = LLVMGetFirstInstruction(currentBlock);
//        while (predValue != null && !predValue.isNull()) {
//            LLVMBasicBlockRef predBlock = LLVMGetInstructionParent(predValue);
//            if (predBlock != null && !predBlock.isNull() && !blocksEqual(predBlock, currentBlock)) {
//                if (isGlobalVariableModifiedBefore(global, predBlock, visited)) {
//                    return true;
//                }
//            }
//            predValue = LLVMGetPreviousInstruction(predValue);
//        }
//
//        return false;
//    }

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

        cleanupModule(module);
        boolean changed;
        do {
            changed = false;

            // 执行常量传播优化
            constantPropagationPass();

            // 执行死代码消除
            if (module != null && !module.isNull()) {
                deadCodeEliminationPass();
            }

            // 执行未使用变量消除
            unusedVariableEliminationPass();

            // 合并无条件跳转基本块
            LLVMValueRef function = LLVMGetFirstFunction(module);
            while (function != null) {
                if (LLVMGetFirstBasicBlock(function) != null) {
                    changed |= mergeUnconditionalJumpBlocks(function);
                }
                function = LLVMGetNextFunction(function);
            }

            // 检查IR是否发生变化
            changed = checkIRChanged();

        } while (changed);

        addMissingTerminators();


        do {
            changed = false;

            // 执行常量传播优化
            constantPropagationPass();

            // 执行死代码消除
            if (module != null && !module.isNull()) {
                deadCodeEliminationPass();
            }

            // 执行未使用变量消除
            unusedVariableEliminationPass();

            // 合并无条件跳转基本块
            LLVMValueRef function = LLVMGetFirstFunction(module);
            while (function != null) {
                if (LLVMGetFirstBasicBlock(function) != null) {
                    changed |= mergeUnconditionalJumpBlocks(function);
                }
                function = LLVMGetNextFunction(function);
            }

            // 检查IR是否发生变化
            changed = checkIRChanged();

        } while (changed);

        // 保存优化后的IR



        dumpCurrentIR("finally");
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
        //常量传播阶段处理function的函数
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


    //这是最开始的收集局部变量的函数
//    private void collectVariables(LLVMValueRef function) {
//        System.out.println("\n--- 收集变量信息 ---");
//        allVariables.clear();
//
//        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
//        while (block != null) {
//            LLVMValueRef inst = LLVMGetFirstInstruction(block);
//            while (inst != null) {
//                // 收集定义的变量
//                if (definesVariable(inst)) {
//                    allVariables.add(inst);
//                }
//
//                // 收集使用的变量
//                int numOperands = LLVMGetNumOperands(inst);
//                for (int i = 0; i < numOperands; i++) {
//                    LLVMValueRef operand = LLVMGetOperand(inst, i);
//                    if (isLocalVariable(operand)) {
//                        allVariables.add(operand);
//                    }
//                }
//
//                inst = LLVMGetNextInstruction(inst);
//            }
//            block = LLVMGetNextBasicBlock(block);
//        }
//
//        System.out.println("收集到 " + allVariables.size() + " 个变量");
//    }


        //添加处理逻辑处理全局变量
    private void collectVariables(LLVMValueRef function) {
        System.out.println("\n--- 收集变量信息 ---");
        allVariables.clear();

        // 先收集全局变量
        LLVMValueRef global = LLVMGetFirstGlobal(module);
        while (global != null && !global.isNull()) {
            allVariables.add(global);
            global = LLVMGetNextGlobal(global);
        }

        // 收集局部变量
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                if (definesVariable(inst)) {
                    allVariables.add(inst);
                }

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


    //1400分的数据流分析
//    private void initializeDataFlow(LLVMValueRef function) {
//        System.out.println("\n--- 初始化数据流分析 ---");
//        inValues.clear();
//        outValues.clear();
//        workList.clear();
//
//        // 初始化所有语句的in和out值
//        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
//        while (block != null) {
//            LLVMValueRef inst = LLVMGetFirstInstruction(block);
//            while (inst != null) {
//                Map<LLVMValueRef, ConstantValue> inMap = new HashMap<>();
//                Map<LLVMValueRef, ConstantValue> outMap = new HashMap<>();
//
//                // 为所有变量初始化为UNDEF
//                for (LLVMValueRef var : allVariables) {
//                    inMap.put(var, ConstantValue.UNDEF);
//                    outMap.put(var, ConstantValue.UNDEF);
//                }
//
//                inValues.put(inst, inMap);
//                outValues.put(inst, outMap);
//                workList.add(inst);
//
//                inst = LLVMGetNextInstruction(inst);
//            }
//            block = LLVMGetNextBasicBlock(block);
//        }
//
//        System.out.println("数据流分析初始化完成，工作队列大小: " + workList.size());
//    }


    private void initializeDataFlow(LLVMValueRef function) {
        System.out.println("\n--- 初始化数据流分析 ---");
        inValues.clear();
        outValues.clear();
        workList.clear();

        // 处理全局变量的初始值
        Map<LLVMValueRef, ConstantValue> initialGlobalValues = new HashMap<>();
        LLVMValueRef global = LLVMGetFirstGlobal(module);
        while (global != null && !global.isNull()) {
            LLVMValueRef initializer = LLVMGetInitializer(global);
            if (initializer != null && LLVMIsAConstantInt(initializer) != null) {
                initialGlobalValues.put(global, ConstantValue.createConstant(LLVMConstIntGetSExtValue(initializer)));
            } else {
                initialGlobalValues.put(global, ConstantValue.UNDEF);
            }
            global = LLVMGetNextGlobal(global);
        }

        // 初始化所有语句的in和out值
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef inst = LLVMGetFirstInstruction(block);
            while (inst != null) {
                Map<LLVMValueRef, ConstantValue> inMap = new HashMap<>();
                Map<LLVMValueRef, ConstantValue> outMap = new HashMap<>();

                // 为所有变量初始化值
                for (LLVMValueRef var : allVariables) {
                    if (initialGlobalValues.containsKey(var)) {
                        inMap.put(var, initialGlobalValues.get(var));
                        outMap.put(var, initialGlobalValues.get(var));
                    } else {
                        inMap.put(var, ConstantValue.UNDEF);
                        outMap.put(var, ConstantValue.UNDEF);
                    }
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
            case LLVMZExt:
                handleZExtInstruction(stmt, outVals);
                break;
            case LLVMICmp:
                handleICmpInstruction(stmt, outVals);
                break;
        }

        return outVals;
    }

    ////1400分的handleStoreInstruction
//    private void handleStoreInstruction(LLVMValueRef store, Map<LLVMValueRef, ConstantValue> vals) {
//        LLVMValueRef value = LLVMGetOperand(store, 0);
//        LLVMValueRef pointer = LLVMGetOperand(store, 1);
//
//        ConstantValue constVal = getConstantValue(value, vals);
//
//        // 这里需要找到被存储到的变量（alloca指令）
//        if (LLVMGetInstructionOpcode(pointer) == LLVMAlloca) {
//            vals.put(pointer, constVal);
//        }
//    }


    private void handleStoreInstruction(LLVMValueRef store, Map<LLVMValueRef, ConstantValue> vals) {
        LLVMValueRef value = LLVMGetOperand(store, 0);
        LLVMValueRef pointer = LLVMGetOperand(store, 1);

        // 获取存储值的常量值
        ConstantValue constVal = getConstantValue(value, vals);

        // 同时处理全局变量和局部变量
        if (LLVMGetInstructionOpcode(pointer) == LLVMAlloca || isGlobalValue(pointer)) {
            vals.put(pointer, constVal);
        }
    }

    private void handleLoadInstruction(LLVMValueRef load, Map<LLVMValueRef, ConstantValue> vals) {
        LLVMValueRef pointer = LLVMGetOperand(load, 0);

        // 1. 如果是全局变量
        if (isGlobalValue(pointer)) {
            // 先获取全局变量的初始值
            ConstantValue initialValue = null;
            LLVMValueRef initializer = LLVMGetInitializer(pointer);
            if (initializer != null && LLVMIsAConstantInt(initializer) != null) {
                initialValue = ConstantValue.createConstant(LLVMConstIntGetSExtValue(initializer));
            }

            // 获取当前的值(考虑之前可能有store修改过)
            ConstantValue currentValue = vals.get(pointer);

            // 如果当前值存在且不是UNDEF,使用当前值
            if (currentValue != null && !currentValue.isUndef()) {
                vals.put(load, currentValue);
            }
            // 否则使用初始值
            else if (initialValue != null) {
                vals.put(load, initialValue);
            }
            // 如果都没有,标记为NAC
            else {
                vals.put(load, ConstantValue.NAC);
            }
            return;
        }

        // 2. 如果是局部变量
        if (vals.containsKey(pointer)) {
            vals.put(load, vals.get(pointer));
        } else {
            vals.put(load, ConstantValue.NAC);
        }
    }

//    private void handleLoadInstruction(LLVMValueRef load, Map<LLVMValueRef, ConstantValue> vals) {
//        LLVMValueRef pointer = LLVMGetOperand(load, 0);
//
//        // 处理全局变量的初始值
//        if (isGlobalValue(pointer) && globalVarInitialValues.containsKey(pointer)) {
//            LLVMValueRef initialValue = globalVarInitialValues.get(pointer);
//            if (initialValue != null && LLVMIsAConstantInt(initialValue) != null) {
//                long constVal = LLVMConstIntGetSExtValue(initialValue);
//                vals.put(pointer, ConstantValue.createConstant(constVal));
//            }
//        }
//
//        // 统一处理全局变量和局部变量
//        if (vals.containsKey(pointer)) {
//            vals.put(load, vals.get(pointer));
//        } else {
//            vals.put(load, ConstantValue.NAC);
//        }
//    }

    //1400分的
//    private void handleLoadInstruction(LLVMValueRef load, Map<LLVMValueRef, ConstantValue> vals) {
//        LLVMValueRef pointer = LLVMGetOperand(load, 0);
//
//        // 检查是否是全局常量
//        if (isGlobalValue(pointer)) {
//            ConstantValue globalConst = getGlobalConstantValue(pointer);
//            if (globalConst != null) {
//                vals.put(load, globalConst);
//                return;
//            }
//        }
//
//        // 检查局部变量
//        if (vals.containsKey(pointer)) {
//            vals.put(load, vals.get(pointer));
//        } else {
//            vals.put(load, ConstantValue.NAC);
//        }
//    }


//    private void handleLoadInstruction(LLVMValueRef load, Map<LLVMValueRef, ConstantValue> vals) {
//        LLVMValueRef pointer = LLVMGetOperand(load, 0);
//
//        // 检查是否是全局变量
//        if (isGlobalValue(pointer)) {
//            LLVMValueRef initialValue = globalVarInitialValues.get(pointer);
//            if (initialValue != null) {
//                // 检查在当前位置是否被修改过
//                LLVMBasicBlockRef currentBlock = LLVMGetInstructionParent(load);
//                Set<LLVMBasicBlockRef> visited = new HashSet<>();
//
//                if (!isGlobalVariableModifiedBefore(pointer, currentBlock, visited)) {
//                    // 如果没有被修改过，使用初始值
//                    long constVal = LLVMConstIntGetSExtValue(initialValue);
//                    vals.put(load, ConstantValue.createConstant(constVal));
//                    return;
//                }
//            }
//            vals.put(load, ConstantValue.NAC);
//            return;
//        }
//
//        // 检查局部变量
//        if (vals.containsKey(pointer)) {
//            vals.put(load, vals.get(pointer));
//        } else {
//            vals.put(load, ConstantValue.NAC);
//        }
//    }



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



    /// 添加常量传播阶段对于icmp,zext指令的处理

    private void handleZExtInstruction(LLVMValueRef inst, Map<LLVMValueRef, ConstantValue> vals) {
        LLVMValueRef operand = LLVMGetOperand(inst, 0);
        ConstantValue operandVal = getConstantValue(operand, vals);

        if (operandVal.isConstant()) {
            // 零扩展就是保持值不变，只是类型转换
            vals.put(inst, ConstantValue.createConstant(operandVal.getValue()));
        } else {
            vals.put(inst, ConstantValue.NAC);
        }
    }

    private void handleICmpInstruction(LLVMValueRef inst, Map<LLVMValueRef, ConstantValue> vals) {
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);
        int predicate = LLVMGetICmpPredicate(inst);

        ConstantValue leftVal = getConstantValue(lhs, vals);
        ConstantValue rightVal = getConstantValue(rhs, vals);

        if (leftVal.isConstant() && rightVal.isConstant()) {
            boolean result = evaluateICmp(leftVal.getValue(), rightVal.getValue(), predicate);
            vals.put(inst, ConstantValue.createConstant(result ? 1 : 0));
        } else {
            vals.put(inst, ConstantValue.NAC);
        }
    }

    private boolean evaluateICmp(long left, long right, int predicate) {
        switch (predicate) {
            case LLVMIntEQ:  return left == right;
            case LLVMIntNE:  return left != right;
            case LLVMIntSGT: return left > right;
            case LLVMIntSGE: return left >= right;
            case LLVMIntSLT: return left < right;
            case LLVMIntSLE: return left <= right;
            default: return false;
        }
    }



    ///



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
                if (outValues.containsKey(inst) && LLVMGetInstructionOpcode(inst) != LLVMAlloca) {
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

    private void deadCodeEliminationPass() {
        System.out.println("\n=== 执行死代码消除 ===");

        boolean changed;
        do {
            changed = false;
            LLVMValueRef function = LLVMGetFirstFunction(module);

            while (function != null && !function.isNull()) {
                if (LLVMGetFirstBasicBlock(function) != null) {
                    changed |= eliminateDeadCode(function);
                }
                function = LLVMGetNextFunction(function);
            }
        } while (changed);

        dumpCurrentIR("After Dead Code Elimination");
    }


    private boolean eliminateDeadCode(LLVMValueRef function) {
        try {
            boolean changed = false;

            // 构建基本块级CFG
            Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors = new HashMap<>();
            Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors = new HashMap<>();
            buildCFG(function, predecessors, successors);

            // 1. 先处理常量条件
            changed = handleConstantConditions(function, predecessors, successors);

            // 2. 更新CFG
            if (changed) {
                predecessors.clear();
                successors.clear();
                buildCFG(function, predecessors, successors);
            }

            // 3. 删除不可达代码
            if (removeUnreachableBlocks(function, predecessors)) {
                changed = true;
                // 再次更新CFG
                predecessors.clear();
                successors.clear();
                buildCFG(function, predecessors, successors);
            }

            // 4. 合并冗余跳转
            if (mergeRedundantJumps(function, predecessors, successors)) {
                changed = true;
            }

            return changed;

        } catch (Exception e) {
            System.err.println("处理函数 " + LLVMGetValueName(function).getString() +
                    " 的死代码消除时出错: " + e.getMessage());
            return false;
        }
    }

//
//    private void buildCFG(LLVMValueRef function,
//                          Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors,
//                          Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors) {
//        // 初始化集合
//        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
//        while (block != null && !block.isNull()) {
//            predecessors.put(block, new HashSet<>());
//            successors.put(block, new HashSet<>());
//            block = LLVMGetNextBasicBlock(block);
//        }
//
//        // 建立前驱后继关系
//        block = LLVMGetFirstBasicBlock(function);
//        while (block != null && !block.isNull()) {
//            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
//            if (terminator != null && !terminator.isNull()) {
//                try {
//                    int numSuccessors = LLVMGetNumSuccessors(terminator);
//                    for (int i = 0; i < numSuccessors; i++) {
//                        LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
//                        if (successor != null && !successor.isNull() &&
//                                successors.containsKey(block) && predecessors.containsKey(successor)) {
//                            successors.get(block).add(successor);
//                            predecessors.get(successor).add(block);
//                        }
//                    }
//                } catch (Exception e) {
//                    System.err.println("处理基本块" + getBlockName(block) + "的后继时出错");
//                }
//            }
//            block = LLVMGetNextBasicBlock(block);
//        }
//    }

    private void buildCFG(LLVMValueRef function,
                          Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors,
                          Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors) {
        // 1. 初始化所有基本块的集合
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null && !block.isNull()) {
            predecessors.put(block, new HashSet<>());
            successors.put(block, new HashSet<>());
            block = LLVMGetNextBasicBlock(block);
        }

        // 2. 建立前驱后继关系
        block = LLVMGetFirstBasicBlock(function);
        while (block != null && !block.isNull()) {
            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
            if (terminator != null && !terminator.isNull()) {
                // 获取终结指令的操作数个数
                int numOperands = LLVMGetNumOperands(terminator);
                int numSuccessors = LLVMGetNumSuccessors(terminator);

                // 处理条件分支和无条件跳转
                for (int i = 0; i < numSuccessors; i++) {
                    LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
                    if (successor != null && !successor.isNull()) {
                        // 建立双向关系
                        successors.get(block).add(successor);
                        predecessors.get(successor).add(block);
                    }
                }
            }
            block = LLVMGetNextBasicBlock(block);
        }

        // 3. 打印调试信息
        System.out.println("\n基本块级CFG构建完成:");
        dumpCurrentIR("当前的IR如下：");
        block = LLVMGetFirstBasicBlock(function);
        while (block != null && !block.isNull()) {
            System.out.println("Block " + getBlockName(block) + ":");
            System.out.println("  前驱: " + formatBlockSet(predecessors.get(block)));
            System.out.println("  后继: " + formatBlockSet(successors.get(block)));
            block = LLVMGetNextBasicBlock(block);
        }
    }

    // 格式化基本块集合为字符串
    private String formatBlockSet(Set<LLVMBasicBlockRef> blocks) {
        if (blocks.isEmpty()) return "[]";
        StringBuilder sb = new StringBuilder("[");
        for (LLVMBasicBlockRef b : blocks) {
            sb.append(getBlockName(b)).append(", ");
        }
        sb.setLength(sb.length() - 2);
        sb.append("]");
        return sb.toString();
    }



    private boolean handleConstantConditions(LLVMValueRef function,
                                             Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors,
                                             Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors) {
        boolean changed = false;
        List<LLVMValueRef> toUpdate = new ArrayList<>();

        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
            if (terminator != null && LLVMGetInstructionOpcode(terminator) == LLVMBr) {
                int numOperands = LLVMGetNumOperands(terminator);
                if (numOperands == 3) {
                    LLVMValueRef condition = LLVMGetOperand(terminator, 0);
                    if (condition != null && LLVMIsAConstantInt(condition) != null) {
                        toUpdate.add(terminator);
                        changed = true;
                    }
                }
            }
            block = LLVMGetNextBasicBlock(block);
        }

        LLVMBuilderRef builder = LLVMCreateBuilderInContext(LLVMGetModuleContext(module));

        for (LLVMValueRef terminator : toUpdate) {
            LLVMValueRef condition = LLVMGetOperand(terminator, 0);
            long condValue = LLVMConstIntGetSExtValue(condition);



            // 修正：直接使用条件值选择分支
            // 操作数1(index=1)是真分支，操作数2(index=2)是假分支
            LLVMBasicBlockRef targetBlock = LLVMValueAsBasicBlock(
                    LLVMGetOperand(terminator, condValue == 0 ? 1 : 2)
            );




            LLVMPositionBuilderBefore(builder, terminator);
            LLVMBuildBr(builder, targetBlock);
            LLVMInstructionEraseFromParent(terminator);

            System.out.println("简化常量条件分支到: " + getBlockName(targetBlock));
        }

        LLVMDisposeBuilder(builder);
        return changed;
    }

    private boolean removeUnreachableBlocks(LLVMValueRef function,
                                            Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors) {
        boolean changed = false;
        Set<LLVMBasicBlockRef> reachableBlocks = new HashSet<>();
        System.out.println("========执行removeUnreachableBlocks=========");
        dumpCurrentIR("removeUnreachableBlocks执行前的IR");
        // 从入口块开始进行可达性分析
        LLVMBasicBlockRef entryBlock = LLVMGetFirstBasicBlock(function);
        if (entryBlock != null) {
            markReachableBlocks(entryBlock, reachableBlocks);

            // 收集不可达块
            LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
            List<LLVMBasicBlockRef> unreachableBlocks = new ArrayList<>();

            while (block != null) {
                LLVMBasicBlockRef nextBlock = LLVMGetNextBasicBlock(block);
                // 只有在确定block不可达时才添加到删除列表
                if (!reachableBlocks.contains(block) &&
                        isDefinitelyUnreachable(block)) { // 新增判断
                    unreachableBlocks.add(block);
                    changed = true;
                }
                block = nextBlock;
            }

            // 安全删除不可达块
            for (LLVMBasicBlockRef unreachable : unreachableBlocks) {
                System.out.println("删除不可达基本块: " + getBlockName(unreachable));
                safeDeleteBasicBlock(unreachable, function);
            }
        }

        dumpCurrentIR("removeUnreachableBlocks执行后的IR");

        return changed;
    }


    // 新增:判断基本块是否确定不可达
    private boolean isDefinitelyUnreachable(LLVMBasicBlockRef block) {
        // 检查是否有任何前驱块能够到达当前块
        LLVMValueRef function = LLVMGetBasicBlockParent(block);
        LLVMBasicBlockRef currentBlock = LLVMGetFirstBasicBlock(function);

        while (currentBlock != null) {
            if (!blocksEqual(currentBlock, block)) {
                LLVMValueRef terminator = LLVMGetBasicBlockTerminator(currentBlock);
                if (terminator != null && LLVMGetInstructionOpcode(terminator) == LLVMBr) {

                    // 检查是否有分支指向当前块
                    int numSuccessors = LLVMGetNumSuccessors(terminator);
                    for (int i = 0; i < numSuccessors; i++) {
                        LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
                        if (blocksEqual(successor, block)) {
                            // 如果是条件分支且条件不是常量，则块是可达的
                            if (numSuccessors > 1) {
                                LLVMValueRef condition = LLVMGetOperand(terminator, 0);
                                if (LLVMIsAConstantInt(condition) == null) {
                                    return false; // 条件不是常量，两个分支都可能可达
                                }
                                // 如果是常量条件，检查是否指向当前块
                                long condValue = LLVMConstIntGetSExtValue(condition);
                                if ((condValue != 0 && i == 0) || (condValue == 0 && i == 1)) {
                                    return false; // 常量条件指向当前块
                                }
                            } else {
                                return false; // 无条件分支指向当前块
                            }
                        }
                    }
                }
            }
            currentBlock = LLVMGetNextBasicBlock(currentBlock);
        }

        // 检查是否为函数入口块
        if (blocksEqual(block, LLVMGetFirstBasicBlock(function))) {
            return false; // 入口块总是可达的
        }

        return true; // 没有找到任何到达当前块的路径
    }


    // 新增：安全删除基本块的方法
    private void safeDeleteBasicBlock(LLVMBasicBlockRef blockToDelete, LLVMValueRef function) {
        try {
            // 1. 移除所有来自其他块对这个块的引用
            removeIncomingReferences(blockToDelete, function);

            // 2. 清理这个块内的所有指令
            cleanupBlockInstructions(blockToDelete);

            // 3. 删除基本块
            LLVMDeleteBasicBlock(blockToDelete);

        } catch (Exception e) {
            System.err.println("删除基本块时出错: " + e.getMessage());
        }
    }

    // 移除其他块对目标块的引用
    private void removeIncomingReferences(LLVMBasicBlockRef targetBlock, LLVMValueRef function) {
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        LLVMBuilderRef builder = LLVMCreateBuilderInContext(LLVMGetModuleContext(module));

        try {
            while (block != null && !block.isNull()) {
                if (!blocksEqual(block, targetBlock)) {
                    LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
                    if (terminator != null && !terminator.isNull()) {
                        // 检查终结指令是否引用了目标块
                        boolean needsReplacement = false;
                        int numSuccessors = LLVMGetNumSuccessors(terminator);

                        for (int i = 0; i < numSuccessors; i++) {
                            LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
                            if (blocksEqual(successor, targetBlock)) {
                                needsReplacement = true;
                                break;
                            }
                        }

                        if (needsReplacement) {
                            // 如果是条件分支且只有一个分支引用目标块，转换为无条件分支
                            if (LLVMGetInstructionOpcode(terminator) == LLVMBr && numSuccessors == 2) {
                                LLVMBasicBlockRef otherBranch = null;
                                for (int i = 0; i < 2; i++) {
                                    LLVMBasicBlockRef succ = LLVMGetSuccessor(terminator, i);
                                    if (!blocksEqual(succ, targetBlock)) {
                                        otherBranch = succ;
                                        break;
                                    }
                                }

                                if (otherBranch != null) {
                                    LLVMPositionBuilderBefore(builder, terminator);
                                    LLVMBuildBr(builder, otherBranch);
                                    LLVMInstructionEraseFromParent(terminator);
                                    System.out.println("修复分支指令：重定向到 " + getBlockName(otherBranch));
                                }
                            }
                            // 如果两个分支都指向目标块，或者是无条件分支，则需要插入unreachable
                            else {
                                LLVMPositionBuilderBefore(builder, terminator);
                                LLVMBuildUnreachable(builder);
                                LLVMInstructionEraseFromParent(terminator);
                                System.out.println("插入unreachable指令");
                            }
                        }
                    }
                }
                block = LLVMGetNextBasicBlock(block);
            }
            // 清理PHI节点中对目标块的引用
            cleanupPhiReferences(targetBlock, function);

        } finally {
            LLVMDisposeBuilder(builder);
        }
    }

    // 清理PHI节点中的引用
    private void cleanupPhiReferences(LLVMBasicBlockRef targetBlock, LLVMValueRef function) {
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);

        while (block != null && !block.isNull()) {
            if (!blocksEqual(block, targetBlock)) {
                LLVMValueRef instruction = LLVMGetFirstInstruction(block);

                while (instruction != null && !instruction.isNull()) {
                    LLVMValueRef nextInst = LLVMGetNextInstruction(instruction);

                    if (LLVMIsAPHINode(instruction) != null) {
                        // 移除PHI节点中来自目标块的条目
                        removePHIIncomingBlock(instruction, targetBlock);
                    }

                    instruction = nextInst;
                }
            }
            block = LLVMGetNextBasicBlock(block);
        }
    }

    // 移除PHI节点中来自特定块的条目
    private void removePHIIncomingBlock(LLVMValueRef phiNode, LLVMBasicBlockRef blockToRemove) {
        try {
            int numIncoming = LLVMCountIncoming(phiNode);
            for (int i = numIncoming - 1; i >= 0; i--) {
                LLVMBasicBlockRef incomingBlock = LLVMGetIncomingBlock(phiNode, i);
                if (blocksEqual(incomingBlock, blockToRemove)) {
                    // 注意：LLVM C API可能没有直接的删除方法，需要重建PHI节点
                    // 这里可能需要更复杂的处理
                    System.out.println("需要从PHI节点移除来自 " + getBlockName(blockToRemove) + " 的条目");
                }
            }
        } catch (Exception e) {
            System.err.println("处理PHI节点时出错: " + e.getMessage());
        }
    }

    // 清理块内指令
    private void cleanupBlockInstructions(LLVMBasicBlockRef block) {
        // 清理块内所有指令的使用
        LLVMValueRef instruction = LLVMGetFirstInstruction(block);
        while (instruction != null && !instruction.isNull()) {
            LLVMValueRef nextInst = LLVMGetNextInstruction(instruction);

            // 如果指令有使用者，用undef替换
            if (LLVMGetFirstUse(instruction) != null) {
                LLVMValueRef undefVal = LLVMGetUndef(LLVMTypeOf(instruction));
                LLVMReplaceAllUsesWith(instruction, undefVal);
            }

            instruction = nextInst;
        }
    }



    private void markReachableBlocks(LLVMBasicBlockRef block, Set<LLVMBasicBlockRef> reachableBlocks) {
        if (reachableBlocks.contains(block)) {
            return;
        }

        reachableBlocks.add(block);

        // 递归标记所有后继块
        LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
        if (terminator != null) {
            int opcode = LLVMGetInstructionOpcode(terminator);

            // 对条件分支,两个分支都要标记为可达
            if (opcode == LLVMBr) {
                int numSuccessors = LLVMGetNumSuccessors(terminator);
                for (int i = 0; i < numSuccessors; i++) {
                    LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, i);
                    if (successor != null) {
                        markReachableBlocks(successor, reachableBlocks);
                    }
                }
            }
        }
    }

    private boolean blocksEqual(LLVMBasicBlockRef block1, LLVMBasicBlockRef block2) {
        return block1.address() == block2.address();
    }

    private boolean mergeRedundantJumps(LLVMValueRef function,
                                        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors,
                                        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors) {
        boolean changed = false;
        LLVMBuilderRef builder = LLVMCreateBuilderInContext(LLVMGetModuleContext(module));
        dumpCurrentIR("！！！！！合并冗余跳转之前的IR！！！！！");

        try {
            LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
            while (block != null) {
                // 1. 检查当前块是否可以被合并到其唯一前驱
                if (!blocksEqual(block, LLVMGetFirstBasicBlock(function)) &&
                        predecessors.get(block).size() == 1) {

                    LLVMBasicBlockRef predBlock = predecessors.get(block).iterator().next();
                    LLVMValueRef predTerminator = LLVMGetBasicBlockTerminator(predBlock);

                    // 检查前驱是否以无条件跳转结束
                    if (predTerminator != null &&
                            LLVMGetInstructionOpcode(predTerminator) == LLVMBr &&
                            LLVMGetNumOperands(predTerminator) == 1) {

                        // 将当前块的指令移动到前驱块
                        LLVMInstructionEraseFromParent(predTerminator);
                        LLVMPositionBuilderAtEnd(builder, predBlock);

                        LLVMValueRef inst = LLVMGetFirstInstruction(block);
                        while (inst != null) {
                            LLVMValueRef nextInst = LLVMGetNextInstruction(inst);
                            LLVMInstructionRemoveFromParent(inst);
                            LLVMInsertIntoBuilder(builder, inst);
                            inst = nextInst;
                        }

                        System.out.println("合并冗余跳转: " + getBlockName(predBlock) + " -> " + getBlockName(block));

                        // 更新PHI节点引用
                        updatePhiNodes(block, predBlock);

                        // 删除当前块
                        LLVMDeleteBasicBlock(block);
                        changed = true;
                        dumpCurrentIR("！！！！！合并冗余跳转后IR！！！！！");
                    }
                }

                block = LLVMGetNextBasicBlock(block);
            }
        } catch (Exception e) {
            System.err.println("合并基本块时出错: " + e.getMessage());
        } finally {
            LLVMDisposeBuilder(builder);
        }

        return changed;
    }

    private void updatePhiNodes(LLVMBasicBlockRef oldBlock, LLVMBasicBlockRef newBlock) {
        // 更新所有使用oldBlock的PHI节点
        LLVMValueRef oldBlockVal = LLVMBasicBlockAsValue(oldBlock);
        LLVMValueRef newBlockVal = LLVMBasicBlockAsValue(newBlock);

        if (oldBlockVal != null && newBlockVal != null) {
            LLVMUseRef use = LLVMGetFirstUse(oldBlockVal);
            while (use != null && !use.isNull()) {
                LLVMValueRef user = LLVMGetUser(use);
                if (LLVMIsAPHINode(user) != null) {
                    // 更新PHI节点中的基本块引用
                    for (int i = 0; i < LLVMGetNumOperands(user); i += 2) {
                        if (LLVMGetOperand(user, i + 1).equals(oldBlockVal)) {
                            LLVMSetOperand(user, i + 1, newBlockVal);
                        }
                    }
                }
                use = LLVMGetNextUse(use);
            }
        }
    }



private boolean mergeUnconditionalJumpBlocks(LLVMValueRef function) {
    boolean changed = false;
    LLVMBuilderRef builder = LLVMCreateBuilderInContext(LLVMGetModuleContext(module));

    try {
        // 构建CFG
        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors = new HashMap<>();
        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors = new HashMap<>();
        buildCFG(function, predecessors, successors);

        // 遍历所有基本块
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        while (block != null) {
            LLVMBasicBlockRef nextBlock = LLVMGetNextBasicBlock(block);

            // 获取终结指令
            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
            if (terminator != null &&
                    LLVMGetInstructionOpcode(terminator) == LLVMBr &&
                    LLVMGetNumSuccessors(terminator) == 1) {

                // 获取目标块
                LLVMBasicBlockRef target = LLVMGetSuccessor(terminator, 0);

                // 检查目标块是否只有一个前驱且不是自身
                if (target != null &&
                        predecessors.get(target).size() == 1 &&
                        !blocksEqual(block, target)) {

                    // 删除跳转指令
                    LLVMInstructionEraseFromParent(terminator);

                    // 移动target块中的所有指令到当前块末尾
                    LLVMPositionBuilderAtEnd(builder, block);
                    LLVMValueRef inst = LLVMGetFirstInstruction(target);
                    while (inst != null) {
                        LLVMValueRef nextInst = LLVMGetNextInstruction(inst);
                        LLVMInstructionRemoveFromParent(inst);
                        LLVMInsertIntoBuilder(builder, inst);
                        inst = nextInst;
                    }

                    // 删除目标块
                    System.out.println("合并基本块: " + getBlockName(block) + " <- " + getBlockName(target));
                    LLVMDeleteBasicBlock(target);
                    changed = true;

                    // 更新CFG
                    buildCFG(function, predecessors, successors);
                }
            }
            block = nextBlock;
        }

    } finally {
        LLVMDisposeBuilder(builder);
    }

    return changed;
}

    //辅助函数
    private boolean isOnlyBrInstruction(LLVMBasicBlockRef block) {
        LLVMValueRef firstInst = LLVMGetFirstInstruction(block);
        if (firstInst == null || firstInst.isNull()) {
            return false;
        }

        // 计数块内指令数量
        int instCount = 0;
        LLVMValueRef inst = firstInst;
        while (inst != null && !inst.isNull()) {
            instCount++;
            if (instCount > 1) {
                return false;  // 如果有超过一条指令，直接返回false
            }
            inst = LLVMGetNextInstruction(inst);
        }

        // 检查唯一的指令是否为无条件跳转
        return instCount == 1 &&
                LLVMGetInstructionOpcode(firstInst) == LLVMBr &&
                LLVMGetNumOperands(firstInst) == 1;
    }

    private void updateJumpsToBlock(LLVMBasicBlockRef oldBlock, LLVMBasicBlockRef newBlock) {
        LLVMValueRef function = LLVMGetBasicBlockParent(oldBlock);
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);

        while (block != null && !block.isNull()) {
            if (!blocksEqual(block, oldBlock)) {
                LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
                if (terminator != null && !terminator.isNull()) {
                    int numSuccessors = LLVMGetNumSuccessors(terminator);
                    for (int i = 0; i < numSuccessors; i++) {
                        if (blocksEqual(LLVMGetSuccessor(terminator, i), oldBlock)) {
                            LLVMSetSuccessor(terminator, i, newBlock);
                        }
                    }
                }
            }
            block = LLVMGetNextBasicBlock(block);
        }
    }

    private String getBlockName(LLVMBasicBlockRef block) {
        if (block == null || block.isNull()) {
            return "<null>";
        }

        try {
            LLVMValueRef blockValue = LLVMBasicBlockAsValue(block);
            if (blockValue == null || blockValue.isNull()) {
                return "Block@" + block.address();
            }

            BytePointer namePtr = LLVMGetValueName(blockValue);
            if (namePtr != null && !namePtr.isNull()) {
                String name = namePtr.getString();
                if (name != null && !name.isEmpty()) {
                    return name;
                }
            }
        } catch (Exception e) {
            // 如果获取名称过程中出现任何错误，使用地址作为后备方案
            return "Block@" + block.address();
        }

        return "Block@" + block.address();
    }

    private void redirectTerminator(LLVMValueRef terminator, LLVMBasicBlockRef oldTarget, LLVMBasicBlockRef newTarget) {
        int numSuccessors = LLVMGetNumSuccessors(terminator);
        for (int i = 0; i < numSuccessors; i++) {
            if (blocksEqual(LLVMGetSuccessor(terminator, i), oldTarget)) {
                LLVMSetSuccessor(terminator, i, newTarget);
            }
        }
    }

    private void updatePhiNodesForMerge(LLVMBasicBlockRef targetBlock, LLVMBasicBlockRef mergedBlock) {
        LLVMValueRef inst = LLVMGetFirstInstruction(targetBlock);
        while (inst != null && LLVMIsAPHINode(inst) != null) {
            int numIncoming = LLVMCountIncoming(inst);
            for (int i = 0; i < numIncoming; i++) {
                LLVMBasicBlockRef incomingBlock = LLVMGetIncomingBlock(inst, i);
                if (blocksEqual(incomingBlock, mergedBlock)) {
                    // 需要更新PHI节点中的基本块引用
                    // 由于原块被删除，这里需要特殊处理
                    LLVMValueRef incomingValue = LLVMGetIncomingValue(inst, i);
                    // 这里可能需要根据具体情况调整incoming value
                }
            }
            inst = LLVMGetNextInstruction(inst);
        }
    }


    private void cleanupModule(LLVMModuleRef module) {
        System.out.println("\n=== 开始清理冗余指令和空基本块 ===");
        boolean changed;

        do {
            changed = false;
            LLVMValueRef function = LLVMGetFirstFunction(module);

            while (function != null && !function.isNull()) {
                // 跳过空函数
                if (LLVMGetFirstBasicBlock(function) == null) {
                    function = LLVMGetNextFunction(function);
                    continue;
                }

                // 1. 清理多余的跳转指令
                changed |= cleanupRedundantTerminators(function);

                // 2. 删除空基本块
               // changed |= removeEmptyBlocks(function);

                function = LLVMGetNextFunction(function);
            }
        } while (changed);
    }

    private boolean cleanupRedundantTerminators(LLVMValueRef function) {
        boolean changed = false;
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);

        // 构建当前的CFG
        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors = new HashMap<>();
        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors = new HashMap<>();
        buildCFG(function, predecessors, successors);

        while (block != null && !block.isNull()) {
            // 收集块中的所有终结指令
            List<LLVMValueRef> terminators = new ArrayList<>();
            LLVMValueRef inst = LLVMGetFirstInstruction(block);

            while (inst != null && !inst.isNull()) {
                int opcode = LLVMGetInstructionOpcode(inst);
                if (opcode == LLVMRet || opcode == LLVMBr || opcode == LLVMUnreachable) {
                    terminators.add(inst);
                }
                inst = LLVMGetNextInstruction(inst);
            }

            // 处理多个终结指令的情况
            if (terminators.size() > 1) {
                // 获取第一个终结指令的后继块
                Set<LLVMBasicBlockRef> targetBlocks = new HashSet<>();
                LLVMValueRef firstTerminator = terminators.get(0);
                if (LLVMGetInstructionOpcode(firstTerminator) == LLVMBr) {
                    int numSuccessors = LLVMGetNumSuccessors(firstTerminator);
                    for (int i = 0; i < numSuccessors; i++) {
                        targetBlocks.add(LLVMGetSuccessor(firstTerminator, i));
                    }
                }

                // 更新CFG
                successors.put(block, targetBlocks);
                for (LLVMBasicBlockRef targetBlock : targetBlocks) {
                    predecessors.get(targetBlock).add(block);
                }

                // 删除其他终结指令
                for (int i = 1; i < terminators.size(); i++) {
                    LLVMValueRef terminator = terminators.get(i);
                    // 删除该终结指令的所有后继关系
                    if (LLVMGetInstructionOpcode(terminator) == LLVMBr) {
                        int numSuccessors = LLVMGetNumSuccessors(terminator);
                        for (int j = 0; j < numSuccessors; j++) {
                            LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, j);
                            predecessors.get(successor).remove(block);
                        }
                    }
                    System.out.println("删除冗余终结指令: " + LLVMPrintValueToString(terminator).getString());
                    LLVMInstructionEraseFromParent(terminator);
                    changed = true;
                }
            }

            block = LLVMGetNextBasicBlock(block);
        }

        return changed;
    }

//    private boolean removeEmptyBlocks(LLVMValueRef function) {
//        boolean changed = false;
//        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors = new HashMap<>();
//        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors = new HashMap<>();
//
//        // 构建CFG
//        buildCFG(function, predecessors, successors);
//
//        // 收集需要删除的空块
//        List<LLVMBasicBlockRef> blocksToRemove = new ArrayList<>();
//        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
//
//        while (block != null && !block.isNull()) {
//            if (!blocksEqual(block, LLVMGetEntryBasicBlock(function)) && // 不是入口块
//                    isEmptyBlock(block)  // 是空块
//                    ) { // 有前驱块
//
//                blocksToRemove.add(block);
//            }
//            block = LLVMGetNextBasicBlock(block);
//        }
//
//        // 删除空块
//        for (LLVMBasicBlockRef emptyBlock : blocksToRemove) {
//            // 获取空块的唯一后继（如果有）
//            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(emptyBlock);
//            LLVMBasicBlockRef successor = null;
//            if (terminator != null && LLVMGetInstructionOpcode(terminator) == LLVMBr) {
//                successor = LLVMGetSuccessor(terminator, 0);
//            }
//
//            // 重定向所有前驱到后继
//            if (successor != null) {
//                for (LLVMBasicBlockRef pred : predecessors.get(emptyBlock)) {
//                    LLVMValueRef predTerminator = LLVMGetBasicBlockTerminator(pred);
//                    if (predTerminator != null) {
//                        redirectTerminator(predTerminator, emptyBlock, successor);
//                    }
//                }
//            }
//
//            System.out.println("删除空基本块: " + getBlockName(emptyBlock));
//            LLVMDeleteBasicBlock(emptyBlock);
//            changed = true;
//        }
//
//        return changed;
//    }


    private boolean removeEmptyBlocks(LLVMValueRef function) {
        boolean changed = false;
        List<LLVMBasicBlockRef> blocksToRemove = new ArrayList<>();
        LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);
        dumpCurrentIR("------执行removeEmptyBlocks前的IR------");
        // 收集空块
        while (block != null && !block.isNull()) {
            if (!blocksEqual(block, LLVMGetEntryBasicBlock(function)) && isEmptyBlock(block)) {
                blocksToRemove.add(block);
            }
            block = LLVMGetNextBasicBlock(block);
        }

        // 删除空块
        for (LLVMBasicBlockRef emptyBlock : blocksToRemove) {
            // 获取空块的终结指令和后继块
            LLVMValueRef terminator = LLVMGetBasicBlockTerminator(emptyBlock);
            if (terminator != null && !terminator.isNull()) {
                // 获取后继块
                LLVMBasicBlockRef successor = LLVMGetSuccessor(terminator, 0);

                // 重定向所有前驱的终结指令到后继块
                LLVMValueRef predValue = LLVMGetFirstInstruction(emptyBlock);
                while (predValue != null && !predValue.isNull()) {
                    LLVMValueRef nextInst = LLVMGetNextInstruction(predValue);
                    if (LLVMIsABranchInst(predValue) != null ) {
                        // 更新分支指令的目标
                        for (int i = 0; i < LLVMGetNumSuccessors(predValue); i++) {
                            if (blocksEqual(LLVMGetSuccessor(predValue, i), emptyBlock)) {
                                LLVMSetSuccessor(predValue, i, successor);
                            }
                        }
                    }
                    predValue = nextInst;
                }

                // 删除终结指令
                LLVMInstructionEraseFromParent(terminator);
            }

            // 删除基本块
            LLVMDeleteBasicBlock(emptyBlock);
            changed = true;
        }
        dumpCurrentIR("------执行removeEmptyBlocks之后的IR------");
        return changed;
    }



    private boolean isEmptyBlock(LLVMBasicBlockRef block) {
        LLVMValueRef inst = LLVMGetFirstInstruction(block);
        if (inst == null || inst.isNull()) {
            return true;
        }

//        // 只有一个跳转指令的块也认为是空的
//        if (LLVMGetInstructionOpcode(inst) == LLVMBr &&
//                LLVMGetNextInstruction(inst) == null) {
//            return true;
//        }

        return false;
    }

    private void addMissingTerminators() {
        System.out.println("\n=== 开始添加缺失的终结指令 ===");
        LLVMValueRef function = LLVMGetFirstFunction(module);

        while (function != null && !function.isNull()) {
            LLVMBasicBlockRef block = LLVMGetFirstBasicBlock(function);

            while (block != null && !block.isNull()) {
                // 检查基本块是否有终结指令
                LLVMValueRef lastInst = LLVMGetLastInstruction(block);
                if (lastInst == null || !isTerminator(lastInst)) {
                    System.out.println("为基本块添加 return 0");

                    // 创建builder并定位到基本块末尾
                    LLVMBuilderRef builder = LLVMCreateBuilder();
                    LLVMPositionBuilderAtEnd(builder, block);

                    // 创建return 0指令
                    LLVMValueRef zero = LLVMConstInt(LLVMInt32Type(), 0, 0);
                    LLVMBuildRet(builder, zero);

                    LLVMDisposeBuilder(builder);
                }
                block = LLVMGetNextBasicBlock(block);
            }
            function = LLVMGetNextFunction(function);
        }
        System.out.println("=== 完成添加缺失的终结指令 ===\n");
    }

    // 辅助方法：检查是否是终结指令
//    private boolean isTerminator(LLVMValueRef inst) {
//        int opcode = LLVMGetInstructionOpcode(inst);
//        return opcode == LLVMRet || opcode == LLVMBr;
//    }

}