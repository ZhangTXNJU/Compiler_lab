import org.antlr.v4.runtime.tree.ParseTree;
import org.antlr.v4.runtime.tree.RuleNode;
import org.antlr.v4.runtime.tree.TerminalNode;

public class CodeFormatter extends SysYParserBaseVisitor<Void> {
    private int indentLevel = 0;
    private boolean needIndent = false;
    private boolean firstLine = true;
    private static final String INDENT = "    "; // 4 spaces
    private boolean needSkip = false;


    private void printWithIndent(String text) {
        if (needIndent) {
            System.out.print(INDENT.repeat(indentLevel));
            needIndent = false;
        }
        System.out.print(text);
    }

    @Override
    public Void visitChildren(RuleNode node) {
        int n = node.getChildCount();
        for (int i = 0; i < n; i++) {
            ParseTree c = node.getChild(i);
            c.accept(this);
        }
        return null;
    }

    @Override
    public Void visitTerminal(TerminalNode node) {
        String text = node.getText();
        if (text.equals("<EOF>") || text.startsWith("//") || text.startsWith("/*")) return null; // 忽略 EOF & 注释
        printWithIndent(text);
        if (text.equals("const") || text.equals("int") || text.equals("void")
                || text.equals("if") || text.equals("else")
                || text.equals("while") || text.equals("return")) {
            System.out.print(" ");
        }
        return null;
    }

    @Override
    public Void visitBlock(SysYParser.BlockContext ctx) {
        ParseTree parent = ctx.getParent();
        ParseTree grandparent = parent.getParent();
        if (parent instanceof SysYParser.FuncDefContext || grandparent.getText().startsWith("if") ||
                grandparent.getText().startsWith("else")|| grandparent.getText().startsWith("while")) {

            printWithIndent(" {");
        } else {
            printWithIndent("{");
        }
        System.out.println();
        indentLevel++;
        needIndent = true;
        for (int i = 1; i < ctx.getChildCount() - 1; i++) {
            ctx.getChild(i).accept(this);
        }
        indentLevel--;
        //System.out.println();
        printWithIndent("}");
        System.out.println();
        needIndent = true;
        return null;
    }

    @Override
    public Void visitStmt(SysYParser.StmtContext ctx) {
        if (ctx.IF() != null) {
            printWithIndent("if (");
            visit(ctx.cond());
            printWithIndent(")");
            if (ctx.stmt(0).block() != null) {
                visit(ctx.stmt(0).block());
            } else {
                System.out.println();
                indentLevel++;
                needIndent = true;
                visit(ctx.stmt(0));
                indentLevel--;
                needIndent = true;
            }

            // 处理多个 else if 和最后的 else
            int currentIndex = 1;
            while (ctx.stmt(currentIndex) != null) {
                if (ctx.stmt(currentIndex).IF() != null) {
                    needIndent = true;
                    printWithIndent("else if (");
                    visit(ctx.stmt(currentIndex).cond());
                    printWithIndent(")");
                    if (ctx.stmt(currentIndex).stmt(0).block() != null) {
                        visit(ctx.stmt(currentIndex).stmt(0).block());
                    } else {
                        System.out.println();
                        indentLevel++;
                        needIndent = true;
                        visit(ctx.stmt(currentIndex).stmt(0));
                        indentLevel--;
                        needIndent = true;
                    }
                } else {
                    //System.out.println();
                    needIndent = true;
                    printWithIndent("else");
                    if (ctx.stmt(currentIndex).block() != null) {
                        visit(ctx.stmt(currentIndex).block());
                    } else {
                        System.out.println();
                        indentLevel++;
                        needIndent = true;
                        visit(ctx.stmt(currentIndex));
                        indentLevel--;
                        needIndent = true;
                    }
                    break; // 遇到最后的 else 后退出循环
                }
                currentIndex++;
            }
        } else if (ctx.WHILE() != null) {
            printWithIndent("while (");
            visit(ctx.cond());
            printWithIndent(")");
            if (ctx.stmt(0).block() != null) {
                visit(ctx.stmt(0).block());
            } else {
                System.out.println();
                indentLevel++;
                needIndent = true;
                visit(ctx.stmt(0));
                indentLevel--;
                needIndent = true;
            }
        } else if (ctx.BREAK() != null) {
            printWithIndent("break;");
            System.out.println();
            needIndent = true;
        } else if (ctx.CONTINUE() != null) {
            printWithIndent("continue;");
            System.out.println();
            needIndent = true;
        } else if (ctx.RETURN() != null) {
            printWithIndent("return");
            if (ctx.exp() != null) {
                printWithIndent(" ");
                visit(ctx.exp());
            }
            printWithIndent(";");
            System.out.println();
            needIndent = true;
        } else if (ctx.lVal() != null) {
            visit(ctx.lVal());
            printWithIndent(" = ");
            visit(ctx.exp());
            printWithIndent(";");
            System.out.println();
            needIndent = true;
        } else if (ctx.block() != null) {
            visit(ctx.block());
        } else if (ctx.exp() != null) {
            visit(ctx.exp());
            printWithIndent(";");
            System.out.println();
            needIndent = true;
        } else if (ctx.SEMICOLON() != null) {
            printWithIndent(";");
            System.out.println();
            needIndent = true;
        }
        return null;
    }

    @Override
    public Void visitCond(SysYParser.CondContext ctx) {
        if (ctx.getChildCount() == 1) {
            visit(ctx.exp());
        } else if (ctx.getChildCount() == 3 && isCondOperator(ctx.getChild(1).getText())) {
            visit(ctx.getChild(0));
            String operator = ctx.getChild(1).getText();
            printWithIndent(" " + operator + " ");
            visit(ctx.getChild(2));
        } else {
            visit(ctx.getChild(0));
            printWithIndent(" " + ctx.getChild(1).getText() + " ");
            visit(ctx.getChild(2));
        }
        return null;
    }

    private boolean isCondOperator(String text) {
        return text.equals("==") || text.equals("!=") || text.equals("<") || text.equals(">") ||
                text.equals("<=") || text.equals(">=") || text.equals("&&") || text.equals("||");
    }

    @Override
    public Void visitDecl(SysYParser.DeclContext ctx) {
        printWithIndent("");
        visitChildren(ctx);
        System.out.println();
        needIndent = true;
        firstLine = false;
        return null;
    }

    @Override
    public Void visitVarDef(SysYParser.VarDefContext ctx) {
        // 假设 SysYParser.VarDefContext 有获取类型的方法
        //String type = getTypeFromContext(ctx);
        //printWithIndent(type + " ");
        printWithIndent(ctx.IDENT().getText());
        if (ctx.L_BRACKT() != null) {
            for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
                printWithIndent("[");
                visit(ctx.constExp(i));
                printWithIndent("]");
            }
        }
        if (ctx.ASSIGN() != null) {
            printWithIndent(" = ");
            visit(ctx.initVal());
        }
  //      printWithIndent(";");
        return null;
    }
    

    @Override
    public Void visitConstDef(SysYParser.ConstDefContext ctx) {
        //printWithIndent("const int ");
        printWithIndent(ctx.IDENT().getText());
        if (ctx.L_BRACKT() != null) {
            for (int i = 0; i < ctx.L_BRACKT().size(); i++) {
                printWithIndent("[");
                visit(ctx.constExp(i));
                printWithIndent("]");
            }
        }
        printWithIndent(" = ");
        visit(ctx.constInitVal());
        //printWithIndent(";");
        return null;
    }

    @Override
    public Void visitFuncDef(SysYParser.FuncDefContext ctx) {
        if (!firstLine) System.out.println();
        printWithIndent(ctx.funcType().getText() + " " + ctx.IDENT().getText() + "(");
        if (ctx.funcFParams() != null) {
            visit(ctx.funcFParams());
        }
        printWithIndent(")");
        //needIndent = true;
        visit(ctx.block());
        needIndent = true;
        firstLine = false;
        return null;
    }

    @Override
    public Void visitFuncFParams(SysYParser.FuncFParamsContext ctx) {
        for (int i = 0; i < ctx.funcFParam().size(); i++) {
            if (i > 0) {
                printWithIndent(", ");
            }
            visit(ctx.funcFParam(i));
        }
        return null;
    }

    @Override
    public Void visitExp(SysYParser.ExpContext ctx) {
        if (ctx.getChildCount() == 3 && ctx.getChild(0).getText().equals("(")) {
            printWithIndent("(");
            visit(ctx.getChild(1));
            printWithIndent(")");
        } else if (ctx.unaryOp() != null) {
            printWithIndent(ctx.unaryOp().getText());
            java.util.List<SysYParser.ExpContext> expList = ctx.exp();
            if (expList != null && !expList.isEmpty()) {
                for (SysYParser.ExpContext exp : expList) {
                    visit(exp);
                }
            }
        } else if (ctx.getChildCount() == 3 && isBinaryOperator(ctx.getChild(1).getText())) {
            visit(ctx.getChild(0));
            printWithIndent(" " + ctx.getChild(1).getText() + " ");
            visit(ctx.getChild(2));
        } else if (ctx.IDENT() != null && ctx.L_PAREN() != null && ctx.R_PAREN() != null) {
            String identifier = ctx.IDENT().getText();
            printWithIndent(identifier);
            printWithIndent("(");
            if (ctx.funcRParams() != null) {
                visit(ctx.funcRParams());
            }
            printWithIndent(")");
        } else {
            super.visitExp(ctx);
        }
        return null;
    }

    public Void visitFuncRParams(SysYParser.FuncRParamsContext ctx) {
        java.util.List<SysYParser.ParamContext> paramList = ctx.param();
        if (paramList != null && !paramList.isEmpty()) {
            for (int i = 0; i < paramList.size(); i++) {
                SysYParser.ParamContext param = paramList.get(i);
                visit(param.exp()); // 访问 param 中的 exp
                if (i < paramList.size() - 1) {
                    printWithIndent(", ");
                }
            }
        }
        return null;
    }

    private boolean isBinaryOperator(String op) {
        return op.equals("+") || op.equals("-") || op.equals("*") || op.equals("/") || op.equals("%") ||
                op.equals("=") || op.equals("==") || op.equals("!=") || op.equals("<") || op.equals(">") ||
                op.equals("<=") || op.equals(">=") || op.equals("&&") || op.equals("||");
    }

    @Override
    public Void visitConstInitVal(SysYParser.ConstInitValContext ctx) {
        if (ctx.constExp() != null) {
            visit(ctx.constExp());
        } else if (ctx.getChildCount() > 0) {
            printWithIndent("{");
            for (int i = 1; i < ctx.getChildCount() - 1; i++) {
                ParseTree child = ctx.getChild(i);
                if (child.getText().equals(",")) {
                    printWithIndent(", ");
                } else {
                    visit(child);
                }
            }
            printWithIndent("}");
        }
        return null;
    }
    public Void visitInitVal(SysYParser.InitValContext ctx) {
        if (ctx.exp() != null) {
            visit(ctx.exp());
        } else if (ctx.getChildCount() > 0) {
            printWithIndent("{");
            for (int i = 1; i < ctx.getChildCount() - 1; i++) {
                ParseTree child = ctx.getChild(i);
                if (child.getText().equals(",")) {
                    printWithIndent(", ");
                } else {
                    visit(child);
                }
            }
            printWithIndent("}");
        }
        return null;
    }
    

    // 假设的获取类型的方法，需要根据实际情况修改
    private String getTypeFromContext(SysYParser.VarDefContext ctx) {
        // 这里需要根据实际的语法规则来实现获取类型的逻辑
        return "int";
    }
}