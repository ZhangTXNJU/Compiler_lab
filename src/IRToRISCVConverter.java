import org.bytedeco.llvm.LLVM.LLVMBasicBlockRef;
import org.bytedeco.llvm.LLVM.LLVMModuleRef;
import org.bytedeco.llvm.LLVM.LLVMValueRef;

import java.io.IOException;
import java.util.*;

import static org.bytedeco.llvm.global.LLVM.*;

class LiveInterval {
    LLVMValueRef value;
    int start;
    int end;
    String location; // 寄存器或栈位置

    public LiveInterval(LLVMValueRef value, int start) {
        this.value = value;
        this.start = start;
        this.end = -1;
    }

    @Override
    public String toString() {
        return "LiveInterval{" +
                "start=" + start +
                ", end=" + end +
                ", location='" + location + '\'' +
                '}';
    }
}

public class IRToRISCVConverter {
    private LLVMModuleRef module;
    private AsmBuilder builder;
    private Map<LLVMValueRef, String> valueToStackLocation; // 变量到栈位置的映射
    private int stackOffset = 0;
    private int maxStackOffset = 0;

    // Part3新增：活跃区间分析和寄存器分配相关
    private Map<LLVMValueRef, LiveInterval> liveIntervals;
    private List<String> availableRegisters = Arrays.asList("t0", "t1", "t2", "t3", "t4", "t5", "t6");
    private boolean useRegisterAllocation = true; // 控制是否使用寄存器分配

    public IRToRISCVConverter(LLVMModuleRef module, String outputFilePath) throws IOException {
        this.module = module;
        this.builder = new AsmBuilder(outputFilePath);
        this.valueToStackLocation = new HashMap<>();
        this.liveIntervals = new HashMap<>();
    }

    public void convert() throws IOException {
        builder.startDataSection();
        processGlobals();
        builder.startTextSection();
        processFunctions();
        builder.close();
    }

    private void processFunctions() throws IOException {
        for (LLVMValueRef func = LLVMGetFirstFunction(module); func != null; func = LLVMGetNextFunction(func)) {
            if (LLVMGetValueName(func).getString().equals("main")) {
                if (useRegisterAllocation) {
                    collectLiveIntervals(func);
                    linearScanRegisterAllocation();
                }
                processMainFunction(func);
            }
        }
    }

    private void collectLiveIntervals(LLVMValueRef func) {
        liveIntervals.clear();
        int instructionNumber = 1;

        // 第一遍：收集所有变量的start点
        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func); bb != null; bb = LLVMGetNextBasicBlock(bb)) {
            for (LLVMValueRef inst = LLVMGetFirstInstruction(bb); inst != null; inst = LLVMGetNextInstruction(inst)) {
                // 处理指令中的操作数
                for (int i = 0; i < LLVMGetNumOperands(inst); i++) {
                    LLVMValueRef operand = LLVMGetOperand(inst, i);
                    if (!LLVMIsAConstantInt(operand) && !LLVMIsAGlobalVariable(operand)) {
                        if (!liveIntervals.containsKey(operand)) {
                            liveIntervals.put(operand, new LiveInterval(operand, instructionNumber));
                        }
                    }
                }

                // 处理指令本身（如果是结果值）
                if (!LLVMIsAGlobalVariable(inst) && !LLVMIsAConstantInt(inst)) {
                    if (!liveIntervals.containsKey(inst)) {
                        liveIntervals.put(inst, new LiveInterval(inst, instructionNumber));
                    }
                }

                instructionNumber++;
            }
        }

        // 第二遍：确定所有变量的end点
        instructionNumber = 1;
        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func); bb != null; bb = LLVMGetNextBasicBlock(bb)) {
            for (LLVMValueRef inst = LLVMGetFirstInstruction(bb); inst != null; inst = LLVMGetNextInstruction(inst)) {
                // 处理指令中的操作数（更新end点）
                for (int i = 0; i < LLVMGetNumOperands(inst); i++) {
                    LLVMValueRef operand = LLVMGetOperand(inst, i);
                    if (!LLVMIsAConstantInt(operand) && !LLVMIsAGlobalVariable(operand)) {
                        LiveInterval interval = liveIntervals.get(operand);
                        if (interval != null) {
                            interval.end = Math.max(interval.end, instructionNumber);
                        }
                    }
                }

                instructionNumber++;
            }
        }
    }

    private void linearScanRegisterAllocation() {
        // 按start点排序
        List<LiveInterval> sortedIntervals = new ArrayList<>(liveIntervals.values());
        sortedIntervals.sort(Comparator.comparingInt(li -> li.start));

        // 初始化可用寄存器列表
        List<String> freeRegisters = new ArrayList<>(availableRegisters);
        List<LiveInterval> active = new ArrayList<>();

        // 线性扫描算法核心
        for (LiveInterval interval : sortedIntervals) {
            // 释放所有end点小于当前start点的活跃区间
            Iterator<LiveInterval> activeIter = active.iterator();
            while (activeIter.hasNext()) {
                LiveInterval activeInterval = activeIter.next();
                if (activeInterval.end < interval.start) {
                    freeRegisters.add(activeInterval.location);
                    activeIter.remove();
                }
            }

            // 排序可用寄存器，确保分配的一致性
            freeRegisters.sort(Comparator.naturalOrder());

            // 分配寄存器或溢出
            if (freeRegisters.isEmpty()) {
                // 溢出处理：选择end点最大的区间溢出
                LiveInterval spill = active.get(active.size() - 1);
                if (spill.end > interval.end) {
                    // 将spill溢出到栈，interval分配寄存器
                    String spilledLocation = allocateStackLocation(spill.value);
                    spill.location = spilledLocation;
                    interval.location = freeRegisters.remove(0);

                    // 更新active列表，保持按end排序
                    active.remove(spill);
                    active.add(interval);
                    active.sort(Comparator.comparingInt(li -> li.end));
                } else {
                    // interval溢出到栈
                    interval.location = allocateStackLocation(interval.value);
                }
            } else {
                // 分配可用寄存器
                interval.location = freeRegisters.remove(0);
                active.add(interval);
                active.sort(Comparator.comparingInt(li -> li.end));
            }
        }

        // 将分配结果更新到valueToStackLocation
        for (LiveInterval interval : liveIntervals.values()) {
            if (interval.location != null) {
                valueToStackLocation.put(interval.value, interval.location);
            }
        }
    }

    private String allocateStackLocation(LLVMValueRef value) {
        stackOffset -= 4;
        if (stackOffset < maxStackOffset) {
            maxStackOffset = stackOffset;
        }
        String location = stackOffset + "(sp)";
        valueToStackLocation.put(value, location);
        return location;
    }

    // Part1和Part2的方法保持不变，仅修改需要优化的方法
    private void processMainFunction(LLVMValueRef func) throws IOException {
        builder.declareGlobal("main");
        builder.label("main");

        // 计算栈帧大小（16字节对齐）
        stackOffset = 0;
        maxStackOffset = 0;

        // 第一遍：计算最大栈使用量
        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func); bb != null; bb = LLVMGetNextBasicBlock(bb)) {
            for (LLVMValueRef inst = LLVMGetFirstInstruction(bb); inst != null; inst = LLVMGetNextInstruction(inst)) {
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
        builder.addi("sp", "sp", "-" + stackFrameSize);

        // 重置栈偏移，用于实际指令处理
        stackOffset = -4;
        valueToStackLocation.clear();

        // 处理所有基本块
        for (LLVMBasicBlockRef bb = LLVMGetFirstBasicBlock(func); bb != null; bb = LLVMGetNextBasicBlock(bb)) {
            processBasicBlock(bb);
        }

        builder.addi("sp", "sp", String.valueOf(stackFrameSize));
        builder.li("a7", "93");
        builder.ecall();
    }

    // 优化后的指令处理方法
    private void processLoad(LLVMValueRef inst) throws IOException {
        LLVMValueRef ptr = LLVMGetOperand(inst, 0);
        String dest = valueToStackLocation.get(inst);

        if (LLVMIsAGlobalVariable(ptr)) {
            String globalName = LLVMGetValueName(ptr).getString();
            builder.la("t0", globalName);
            builder.lw(dest, "0(t0)");
        } else {
            String src = valueToStackLocation.get(ptr);
            builder.lw(dest, src);
        }
    }

    private void processStore(LLVMValueRef inst) throws IOException {
        LLVMValueRef value = LLVMGetOperand(inst, 0);
        LLVMValueRef ptr = LLVMGetOperand(inst, 1);

        String src = valueToStackLocation.get(value);
        if (src == null) {
            // 可能是常量，需要加载到寄存器
            src = "t0";
            builder.li(src, String.valueOf(LLVMConstIntGetSExtValue(value)));
        }

        if (LLVMIsAGlobalVariable(ptr)) {
            String globalName = LLVMGetValueName(ptr).getString();
            builder.la("t1", globalName);
            builder.sw(src, "0(t1)");
        } else {
            String dest = valueToStackLocation.get(ptr);
            builder.sw(src, dest);
        }
    }

    private void processBinaryOp(LLVMValueRef inst, int opcode) throws IOException {
        String op = getOpCodeName(opcode);
        LLVMValueRef lhs = LLVMGetOperand(inst, 0);
        LLVMValueRef rhs = LLVMGetOperand(inst, 1);
        String result = valueToStackLocation.get(inst);

        String lhsLoc = valueToStackLocation.get(lhs);
        if (lhsLoc == null && LLVMIsAConstantInt(lhs)) {
            lhsLoc = "t0";
            builder.li(lhsLoc, String.valueOf(LLVMConstIntGetSExtValue(lhs)));
        }

        String rhsLoc = valueToStackLocation.get(rhs);
        if (rhsLoc == null && LLVMIsAConstantInt(rhs)) {
            rhsLoc = "t1";
            builder.li(rhsLoc, String.valueOf(LLVMConstIntGetSExtValue(rhs)));
        }

        builder.op2(op, result, lhsLoc, rhsLoc);
    }

    // 其他方法保持不变...
    // 原有代码中的其他方法不需要修改，保持Part1和Part2的功能
}
