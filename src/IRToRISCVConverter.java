import org.bytedeco.llvm.LLVM.*;
import static org.bytedeco.llvm.global.LLVM.*;

import java.io.IOException;
import java.util.*;

import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.bytedeco.llvm.LLVM.LLVMValueRef;
import org.bytedeco.llvm.LLVM.LLVMBasicBlockRef;
import static org.bytedeco.llvm.global.LLVM.*;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;

public class IRToRISCVConverter {
    private final LLVMModuleRef module;
    private final AsmBuilder builder;
    private final Map<LLVMValueRef, Location> addrMap;
    private final Map<LLVMValueRef, int[]> lifeMap;
    private final List<String> registers;
    private int currentLine;
    private int stackSize;
    private static final String TEMP_REG = "t0";
    //private final Map<String, Integer> blockStartLines = new HashMap<>();
    private final Map<String, Integer> blockStartLines;

    public IRToRISCVConverter(LLVMModuleRef module, String outputPath) {
        this.module = module;
        this.builder = new AsmBuilder(outputPath);
        this.addrMap = new HashMap<>();
        this.lifeMap = new HashMap<>();
        this.registers = Arrays.asList(
                "a0","a1","a2","a3","a4","a5","a6","a7",
                "s0","s1","s2","s3","s4","s5","s6","s7","s8","s9","s10","s11",
                "t3","t4","t5","t6"
        );
        this.currentLine = 0;
        this.stackSize = 0;
        this.blockStartLines = new HashMap<>();
    }

    public void convert() throws IOException {
        // 第一遍遍历：处理全局变量和计算生命周期
        processGlobals();
        calculateLifetimes();

        // 分配寄存器
        allocateRegisters();

        // 第二遍遍历：生成代码
        builder.startTextSection();
        for (LLVMValueRef func = LLVMGetFirstFunction(module);
             func != null;
             func = LLVMGetNextFunction(func)) {
            handleFunction(func);
        }

        builder.close();
    }

    private void processGlobals() {
        builder.startDataSection();
        for (LLVMValueRef global = LLVMGetFirstGlobal(module);
             global != null;
             global = LLVMGetNextGlobal(global)) {
            String name = LLVMGetValueName(global).getString();
            long value = LLVMConstIntGetSExtValue(LLVMGetInitializer(global));
            builder.global(name, value);
            addrMap.put(global, new GlobalLocation(name));
        }
    }

    private void calculateLifetimes() {
        for (LLVMValueRef func = LLVMGetFirstFunction(module);
             func != null;
             func = LLVMGetNextFunction(func)) {
            // 遍历每个基本块和指令，记录变量的生命周期
            for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func);
                 bb != null;
                 bb = LLVMGetNextBasicBlock(bb)) {
                for (LLVMValueRef inst = LLVMGetFirstInstruction(bb);
                     inst != null;
                     inst = LLVMGetNextInstruction(inst)) {
                    recordLifetime(inst);
                    currentLine++;
                }
            }
        }
    }













//    private void calculateLifetimes() {
//        currentLine = 0;
//
//        // 1. 构建基本块的控制流图信息
//        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors = new HashMap<>();
//        Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors = new HashMap<>();
//
//        // 2. 记录每个基本块中的定义和使用
//        Map<LLVMBasicBlockRef, Set<LLVMValueRef>> blockDefs = new HashMap<>();
//        Map<LLVMBasicBlockRef, Set<LLVMValueRef>> blockUses = new HashMap<>();
//
//        // 第一遍扫描：收集基本块信息
//        for (LLVMValueRef func = LLVMGetFirstFunction(module);
//             func != null;
//             func = LLVMGetNextFunction(func)) {
//
//            for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func);
//                 bb != null;
//                 bb = LLVMGetNextBasicBlock(bb)) {
//
//                blockDefs.put(bb, new HashSet<>());
//                blockUses.put(bb, new HashSet<>());
//                successors.put(bb, new HashSet<>());
//                predecessors.put(bb, new HashSet<>());
//
//                // 记录基本块起始行
//                String bbName = LLVMGetBasicBlockName(bb).getString();
//                blockStartLines.put(bbName, currentLine);
//
//                analyzeBBInstructions(bb, blockDefs, blockUses, successors);
//            }
//
//            // 建立前驱关系
//            buildPredecessors(successors, predecessors);
//        }
//
//        // 第二遍扫描：计算每个变量的活跃区间
//        for (Map.Entry<LLVMBasicBlockRef, Set<LLVMValueRef>> entry : blockDefs.entrySet()) {
//            for (LLVMValueRef value : entry.getValue()) {
//                if (!lifeMap.containsKey(value)) {
//                    computeValueLifetime(value, entry.getKey(), blockDefs, blockUses, successors, predecessors);
//                }
//            }
//        }
//    }
//
//    private void analyzeBBInstructions(LLVMBasicBlockRef bb,
//                                       Map<LLVMBasicBlockRef, Set<LLVMValueRef>> defs,
//                                       Map<LLVMBasicBlockRef, Set<LLVMValueRef>> uses,
//                                       Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors) {
//        // 分析基本块中的每条指令
//        for (LLVMValueRef inst = LLVMGetFirstInstruction(bb);
//             inst != null;
//             inst = LLVMGetNextInstruction(inst)) {
//
//            // 记录定义
//            String name = LLVMGetValueName(inst).getString();
//            if (!name.isEmpty()) {
//                defs.get(bb).add(inst);
//                lifeMap.put(inst, new int[]{currentLine, currentLine});
//            }
//
//            // 记录使用
//            for (int i = 0; i < LLVMGetNumOperands(inst); i++) {
//                LLVMValueRef operand = LLVMGetOperand(inst, i);
//                if (!isConstOrGlobal(operand)) {
//                    uses.get(bb).add(operand);
//                }
//            }
//
//            // 处理跳转指令
//            if (LLVMGetInstructionOpcode(inst) == LLVMBr) {
//                addSuccessors(inst, bb, successors);
//            }
//
//            currentLine++;
//        }
//    }
//
//    private void computeValueLifetime(LLVMValueRef value,
//                                      LLVMBasicBlockRef defBlock,
//                                      Map<LLVMBasicBlockRef, Set<LLVMValueRef>> defs,
//                                      Map<LLVMBasicBlockRef, Set<LLVMValueRef>> uses,
//                                      Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors,
//                                      Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors) {
//        Set<LLVMBasicBlockRef> liveBlocks = new HashSet<>();
//        Queue<LLVMBasicBlockRef> workList = new LinkedList<>();
//
//        // 从定义点开始分析
//        workList.add(defBlock);
//        liveBlocks.add(defBlock);
//
//        // 向后传播，直到没有新的活跃块
//        while (!workList.isEmpty()) {
//            LLVMBasicBlockRef currentBB = workList.poll();
//
//            for (LLVMBasicBlockRef succ : successors.get(currentBB)) {
//                if (!defs.get(succ).contains(value) &&
//                        (uses.get(succ).contains(value) || hasLiveSuccessor(succ, value, liveBlocks))) {
//                    if (!liveBlocks.contains(succ)) {
//                        liveBlocks.add(succ);
//                        workList.add(succ);
//                    }
//                }
//            }
//        }
//
//        // 更新活跃区间
//        updateLifetime(value, liveBlocks);
//    }
//
//    private void buildPredecessors(
//            Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors,
//            Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> predecessors) {
//
//        // 遍历所有基本块的后继关系，建立前驱关系
//        for (Map.Entry<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> entry : successors.entrySet()) {
//            LLVMBasicBlockRef block = entry.getKey();
//            for (LLVMBasicBlockRef succ : entry.getValue()) {
//                predecessors.get(succ).add(block);
//            }
//        }
//    }
//
//    private boolean isConstOrGlobal(LLVMValueRef value) {
//        return LLVMIsAConstantInt(value) != null ||
//                LLVMIsAGlobalVariable(value) != null ||
//                LLVMGetValueKind(value) == 1;  // 1 表示 label
//    }
//
//    private void addSuccessors(
//            LLVMValueRef inst,
//            LLVMBasicBlockRef bb,
//            Map<LLVMBasicBlockRef, Set<LLVMBasicBlockRef>> successors) {
//
//        int numSucc = LLVMGetNumSuccessors(inst);
//        for (int i = 0; i < numSucc; i++) {
//            LLVMBasicBlockRef succ = LLVMGetSuccessor(inst, i);
//            successors.get(bb).add(succ);
//        }
//    }
//
//    private boolean hasLiveSuccessor(
//            LLVMBasicBlockRef block,
//            LLVMValueRef value,
//            Set<LLVMBasicBlockRef> liveBlocks) {
//
//        // 如果当前块已经在活跃集合中，说明后继块使用了这个变量
//        if (liveBlocks.contains(block)) {
//            return true;
//        }
//
//        // 获取终结指令
//        LLVMValueRef terminator = LLVMGetBasicBlockTerminator(block);
//        if (terminator != null) {
//            // 检查所有后继基本块
//            int numSucc = LLVMGetNumSuccessors(terminator);
//            for (int i = 0; i < numSucc; i++) {
//                LLVMBasicBlockRef succ = LLVMGetSuccessor(terminator, i);
//                if (liveBlocks.contains(succ)) {
//                    return true;
//                }
//            }
//        }
//
//        return false;
//    }
//
//    private void updateLifetime(
//            LLVMValueRef value,
//            Set<LLVMBasicBlockRef> liveBlocks) {
//
//        int startLine = Integer.MAX_VALUE;
//        int endLine = Integer.MIN_VALUE;
//
//        // 遍历所有活跃的基本块，找出最早的定义点和最后的使用点
//        for (LLVMBasicBlockRef block : liveBlocks) {
//            String bbName = LLVMGetBasicBlockName(block).getString();
//            int blockStart = blockStartLines.getOrDefault(bbName, 0);
//
//            for (LLVMValueRef inst = LLVMGetFirstInstruction(block);
//                 inst != null;
//                 inst = LLVMGetNextInstruction(inst)) {
//
//                // 如果这是变量的定义点
//                if (inst.equals(value)) {
//                    startLine = Math.min(startLine, blockStart);
//                }
//
//                // 检查使用点
//                for (int i = 0; i < LLVMGetNumOperands(inst); i++) {
//                    if (LLVMGetOperand(inst, i).equals(value)) {
//                        endLine = Math.max(endLine, blockStart);
//                    }
//                }
//                blockStart++;
//            }
//        }
//
//        // 更新生命周期
//        if (startLine != Integer.MAX_VALUE && endLine != Integer.MIN_VALUE) {
//            lifeMap.put(value, new int[]{startLine, endLine});
//        }
//    }

















    private void recordLifetime(LLVMValueRef inst) {
        // 记录定义点
        if (!LLVMGetValueName(inst).getString().isEmpty()) {
            lifeMap.put(inst, new int[]{currentLine, currentLine});
        }

        // 记录使用点
        int operandCount = LLVMGetNumOperands(inst);
        for (int i = 0; i < operandCount; i++) {
            LLVMValueRef operand = LLVMGetOperand(inst, i);
            if (LLVMIsAGlobalValue(operand) == null &&
                    !LLVMGetValueName(operand).getString().isEmpty()) {
                int[] lifetime = lifeMap.get(operand);
                if (lifetime != null) {
                    lifetime[1] = currentLine;
                }
            }
        }
    }

    private void allocateRegisters() {
        List<Map.Entry<LLVMValueRef, int[]>> intervals = new ArrayList<>(lifeMap.entrySet());
        intervals.sort(Comparator.comparingInt(e -> e.getValue()[0]));

        List<Map.Entry<LLVMValueRef, int[]>> active = new ArrayList<>();
        List<String> freeRegs = new ArrayList<>(registers);
        int nextStackOffset = 0;

        for (Map.Entry<LLVMValueRef, int[]> interval : intervals) {
            // 移除已结束的区间，并回收它们的寄存器
            Iterator<Map.Entry<LLVMValueRef, int[]>> it = active.iterator();
            while (it.hasNext()) {
                Map.Entry<LLVMValueRef, int[]> activeInterval = it.next();
                if (activeInterval.getValue()[1] < interval.getValue()[0]) {
                    Location loc = addrMap.get(activeInterval.getKey());
                    if (loc instanceof RegisterLocation) {
                        // 将释放的寄存器加回可用列表
                        freeRegs.add(((RegisterLocation) loc).toString());
                    }
                    it.remove();
                }
            }

            if (active.size() == registers.size()) {
                // 处理寄存器耗尽的情况
                Map.Entry<LLVMValueRef, int[]> spillInterval =
                        Collections.max(active, Comparator.comparingInt(e -> e.getValue()[1]));

                if (spillInterval.getValue()[1] > interval.getValue()[1]) {
                    // 溢出活跃区间最长的变量
                    String reg = ((RegisterLocation)addrMap.get(spillInterval.getKey())).toString();
                    addrMap.put(spillInterval.getKey(), new StackLocation(nextStackOffset));
                    addrMap.put(interval.getKey(), new RegisterLocation(reg));
                    nextStackOffset += 4;
                    active.remove(spillInterval);
                    active.add(interval);
                } else {
                    // 直接将新区间分配到栈上
                    addrMap.put(interval.getKey(), new StackLocation(nextStackOffset));
                    nextStackOffset += 4;
                }
            } else {
                // 分配新寄存器
                String reg = freeRegs.remove(0);
                addrMap.put(interval.getKey(), new RegisterLocation(reg));
                active.add(interval);
            }
        }

        stackSize = nextStackOffset;
    }
    private void handleFunction(LLVMValueRef func) {
        String name = LLVMGetValueName(func).getString();
        builder.declareGlobal(name);
        builder.label(name);

        // 分配栈空间
        if (stackSize > 0) {
            builder.addi("sp", "sp", "-" + stackSize);
        }

        // 处理基本块
        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func);
             bb != null;
             bb = LLVMGetNextBasicBlock(bb)) {
            handleBasicBlock(bb);
        }
    }

    private void handleBasicBlock(LLVMBasicBlockRef bb) {
        builder.label(LLVMGetBasicBlockName(bb).getString());

        for (LLVMValueRef inst = LLVMGetFirstInstruction(bb);
             inst != null;
             inst = LLVMGetNextInstruction(inst)) {
            processInstruction(inst);
        }
    }

    private void processInstruction(LLVMValueRef inst) {
        int opcode = LLVMGetInstructionOpcode(inst);
        switch (opcode) {
            case LLVMRet:
                generateRet(inst);
                break;
            case LLVMLoad:
                generateLoad(inst);
                break;
            case LLVMStore:
                generateStore(inst);
                break;
            case LLVMAlloca:
                generateAlloca(inst);
                break;
            case LLVMAdd:
            case LLVMSub:
            case LLVMMul:
            case LLVMSDiv:
            case LLVMSRem:
                generateBinaryOp(inst);
                break;
            case LLVMICmp:
                generateIcmp(inst);
                break;
            case LLVMBr:
                generateBranch(inst);
                break;
            case LLVMZExt:  // 添加对 zext 的处理
                generateZExt(inst);
                break;
            default:
                throw new UnsupportedOperationException(
                        "Unsupported instruction: " + opcode);
        }
    }

    // 具体指令生成方法...

    private void generateRet(LLVMValueRef inst) {
        if (LLVMGetNumOperands(inst) > 0) {
            LLVMValueRef retVal = LLVMGetOperand(inst, 0);
            if (LLVMIsAConstantInt(retVal) != null) {
                builder.li("a0", String.valueOf(LLVMConstIntGetSExtValue(retVal)));
            } else {
                Location retLoc = addrMap.get(retVal);
                if (retLoc instanceof RegisterLocation) {
                    if (!retLoc.toString().equals("a0")) {
                        builder.mv("a0", retLoc.toString());
                    }
                } else if (retLoc instanceof StackLocation) {
                    builder.lw("a0", retLoc.toString());
                } else if (retLoc instanceof GlobalLocation) {
                    builder.la("t0", retLoc.toString());
                    builder.lw("a0", "0(t0)");
                }
            }
        }

        // 恢复栈指针并退出
        if (stackSize > 0) {
            builder.addi("sp", "sp", String.valueOf(stackSize));
        }
        builder.li("a7", "93");
        builder.ecall();
    }

    private void generateLoad(LLVMValueRef inst) {
        LLVMValueRef ptr = LLVMGetOperand(inst, 0);
        Location srcLoc = addrMap.get(ptr);
        Location destLoc = addrMap.get(inst);

        // 根据源地址类型选择加载方式
        if (srcLoc instanceof GlobalLocation) {
            // 从全局变量加载
            builder.la("t1", srcLoc.toString());
            builder.lw("t0", "0(t1)");
        } else if (srcLoc instanceof StackLocation) {
            // 从栈中加载
            builder.lw("t0", srcLoc.toString());
        } else if (srcLoc instanceof RegisterLocation) {
            // 从寄存器加载 - 直接移动
            builder.mv("t0", srcLoc.toString());
        }

        // 根据目标地址类型存储结果
        if (destLoc instanceof RegisterLocation) {
            builder.mv(destLoc.toString(), "t0");
        } else if (destLoc instanceof StackLocation) {
            builder.sw("t0", destLoc.toString());
        }
    }

    private void generateStore(LLVMValueRef inst) {
        LLVMValueRef val = LLVMGetOperand(inst, 0);
        LLVMValueRef ptr = LLVMGetOperand(inst, 1);
        Location destLoc = addrMap.get(ptr);

        // 处理源值
        if (LLVMIsAConstantInt(val) != null) {
            // 如果是立即数
            if (destLoc instanceof RegisterLocation) {
                // 直接加载到目标寄存器
                builder.li(destLoc.toString(), String.valueOf(LLVMConstIntGetSExtValue(val)));
            } else {
                // 先加载到临时寄存器
                builder.li(TEMP_REG, String.valueOf(LLVMConstIntGetSExtValue(val)));
            }
        } else {
            // 如果不是立即数
            if (destLoc instanceof RegisterLocation) {
                // 直接移动到目标寄存器
                loadValue(destLoc.toString(), val);
            } else {
                // 先加载到临时寄存器
                loadValue(TEMP_REG, val);
            }
        }

        // 处理目标位置
        if (destLoc instanceof RegisterLocation) {
            // 已经在上面处理过了，不需要额外操作
            return;
        } else if (destLoc instanceof StackLocation) {
            // 存储到栈上
            builder.sw(TEMP_REG, destLoc.toString());
        } else if (destLoc instanceof GlobalLocation) {
            // 存储到全局变量
            builder.la("t1", ((GlobalLocation)destLoc).toString());
            builder.sw(TEMP_REG, "0(t1)");
        }
    }

    // 修改 generateBinaryOp 方法
    private void generateBinaryOp(LLVMValueRef inst) {
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);
        Location destLoc = addrMap.get(inst);

        // 处理左操作数
        if (LLVMIsAConstantInt(lhs) != null) {
            builder.li("t1", String.valueOf(LLVMConstIntGetSExtValue(lhs)));
        } else {
            Location lhsLoc = addrMap.get(lhs);
            if (lhsLoc instanceof RegisterLocation) {
                builder.mv("t1", lhsLoc.toString());
            } else if (lhsLoc instanceof StackLocation) {
                builder.lw("t1", lhsLoc.toString());
            } else if (lhsLoc instanceof GlobalLocation) {
                builder.la("t0", lhsLoc.toString());
                builder.lw("t1", "0(t0)");
            }
        }

        // 处理右操作数
        if (LLVMIsAConstantInt(rhs) != null) {
            long value = LLVMConstIntGetSExtValue(rhs);
            // 对于加法，可以直接使用 addi
            if (LLVMGetInstructionOpcode(inst) == LLVMAdd) {
                if (destLoc instanceof RegisterLocation) {
                    builder.addi(destLoc.toString(), "t1", String.valueOf(value));
                    return;
                }
                builder.addi("t0", "t1", String.valueOf(value));
            } else {
                builder.li("t2", String.valueOf(value));
            }
        } else {
            Location rhsLoc = addrMap.get(rhs);
            if (rhsLoc instanceof RegisterLocation) {
                builder.mv("t2", rhsLoc.toString());
            } else if (rhsLoc instanceof StackLocation) {
                builder.lw("t2", rhsLoc.toString());
            } else if (rhsLoc instanceof GlobalLocation) {
                builder.la("t0", rhsLoc.toString());
                builder.lw("t2", "0(t0)");
            }
        }

        // 执行运算并存储结果
        String op = getOpCode(LLVMGetInstructionOpcode(inst));
        if (destLoc instanceof RegisterLocation) {
            builder.op2(op, destLoc.toString(), "t1", "t2");
        } else {
            builder.op2(op, "t0", "t1", "t2");
            if (destLoc instanceof StackLocation) {
                builder.sw("t0", destLoc.toString());
            } else if (destLoc instanceof GlobalLocation) {
                builder.la("t3", destLoc.toString());
                builder.sw("t0", "0(t3)");
            }
        }
    }


    private String getOpCode(int opcode) {
        switch (opcode) {
            case LLVMAdd:
                return "add";
            case LLVMSub:
                return "sub";
            case LLVMMul:
                return "mul";
            case LLVMSDiv:
                return "div";
            case LLVMSRem:
                return "rem";
            default:
                throw new IllegalStateException("Unexpected opcode");
        }
    }

    private void generateAlloca(LLVMValueRef inst) {
        // Alloca 指令只需要确保变量有对应的栈空间或寄存器
        if (!addrMap.containsKey(inst)) {
            addrMap.put(inst, new StackLocation(stackSize));
            stackSize += 4;
        }
    }


    private void loadValue(String destReg, LLVMValueRef value) {
        if (LLVMIsAConstantInt(value) != null) {
            builder.li(destReg, String.valueOf(LLVMConstIntGetSExtValue(value)));
            return;
        }

        Location loc = addrMap.get(value);
        if (loc instanceof RegisterLocation) {
            if (!destReg.equals(loc.toString())) {
                builder.mv(destReg, loc.toString());
            }
        } else if (loc instanceof StackLocation) {
            builder.lw(destReg, loc.toString());
        } else if (loc instanceof GlobalLocation) {
            builder.la(TEMP_REG, loc.toString());
            builder.lw(destReg, "0(" + TEMP_REG + ")");
        }
    }

    private void generateIcmp(LLVMValueRef inst) {
        int pred = LLVMGetICmpPredicate(inst);
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);
        Location destLoc = addrMap.get(inst);

        // 加载操作数
        loadValue("t1", lhs);
        loadValue("t2", rhs);

        String destReg = (destLoc instanceof RegisterLocation) ?
                destLoc.toString() : "t0";

        switch(pred) {
            case LLVMIntEQ:
                builder.op2("sub", "t0", "t1", "t2");
                builder.seqz(destReg, "t0");
                break;
            case LLVMIntNE:
                builder.op2("sub", "t0", "t1", "t2");
                builder.snez(destReg, "t0");
                break;
            case LLVMIntSGT:
                builder.op2("sgt", destReg, "t1", "t2");
                break;
            case LLVMIntSGE:
                builder.op2("slt", "t0", "t1", "t2");
                builder.seqz(destReg, "t0");
                break;
            case LLVMIntSLT:
                builder.op2("slt", destReg, "t1", "t2");
                break;
            case LLVMIntSLE:
                builder.op2("sgt", "t0", "t1", "t2");
                builder.seqz(destReg, "t0");
                break;
            default:
                throw new IllegalStateException("Unsupported comparison predicate: " + pred);
        }

        // 如果目标不是寄存器，存储结果
        if (!(destLoc instanceof RegisterLocation)) {
            if (destLoc instanceof StackLocation) {
                builder.sw("t0", destLoc.toString());
            }
        }
    }

    private void generateBranch(LLVMValueRef inst) {
        if (LLVMGetNumOperands(inst) == 3) {
            // 条件分支
            LLVMValueRef cond = LLVMGetOperand(inst, 0);
            String trueLabel = LLVMGetBasicBlockName(LLVMValueAsBasicBlock(LLVMGetOperand(inst, 2))).getString();
            String falseLabel = LLVMGetBasicBlockName(LLVMValueAsBasicBlock(LLVMGetOperand(inst, 1))).getString();

            // 加载条件值
            loadValue("t0", cond);
            builder.bne("t0", "x0", trueLabel);
            builder.j(falseLabel);
        } else {
            // 无条件跳转
            String label = LLVMGetBasicBlockName(LLVMValueAsBasicBlock(LLVMGetOperand(inst, 0))).getString();
            builder.j(label);
        }
    }

    private void generateZExt(LLVMValueRef inst) {
        // zext 指令将 i1 扩展为 i32，实际上就是将 0/1 值保持不变
        LLVMValueRef value = LLVMGetOperand(inst, 0);
        Location destLoc = addrMap.get(inst);

        // 加载源值
        if (LLVMIsAConstantInt(value) != null) {
            builder.li("t0", String.valueOf(LLVMConstIntGetSExtValue(value)));
        } else {
            loadValue("t0", value);
        }

        // 存储结果
        if (destLoc instanceof RegisterLocation) {
            // 如果目标是寄存器，直接移动
            builder.mv(destLoc.toString(), "t0");
        } else if (destLoc instanceof StackLocation) {
            // 如果目标是栈，存储到栈上
            builder.sw("t0", destLoc.toString());
        }
    }
}
