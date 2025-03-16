import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.Token;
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
        if (parent instanceof SysYParser.FuncDefContext || parent.getText().startsWith("if") ||
                parent.getText().startsWith("else")|| parent.getText().startsWith("while")) {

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
    //    printWithIndent("");
        if (ctx.IF() != null) {
            printWithIndent("if (");
            visit(ctx.cond());
            printWithIndent(") ");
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
            if (ctx.ELSE() != null) {
     //           System.out.println();
                needIndent = true;
                if (ctx.stmt(1).IF() != null) {
                    printWithIndent("else if (");
                    visit(ctx.stmt(1).cond());
                    printWithIndent(") ");
                    if (ctx.stmt(1).stmt(0).block() != null) {
                        visit(ctx.stmt(1).stmt(0).block());
                    } else {
                        System.out.println();
                        indentLevel++;
                        needIndent = true;
                        visit(ctx.stmt(1).stmt(0));
                        indentLevel--;
                        needIndent = true;
                    }
                } else {
                    printWithIndent("else ");
                    if (ctx.stmt(1).block() != null) {
                        visit(ctx.stmt(1).block());
                    } else {
                        System.out.println();
                        indentLevel++;
                        needIndent = true;
                        visit(ctx.stmt(1));
                        indentLevel--;
                        needIndent = true;
                    }
                }
            }
        } else if (ctx.WHILE() != null) {
            printWithIndent("while (");
            visit(ctx.cond());
            printWithIndent(") ");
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
        }else if (ctx.SEMICOLON() != null) {
            printWithIndent(";");
            System.out.println();
            needIndent = true;
        }
        return null;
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

    //@Override
//    public Void visitExp(SysYParser.ExpContext ctx) {
//        if (ctx.getChildCount() == 3 && ctx.getChild(0).getText().equals("(")) {
//            printWithIndent("(");
//            visit(ctx.getChild(1));
//            printWithIndent(")");
//        } else if (ctx.unaryOp() != null) {
//            printWithIndent(ctx.unaryOp().getText());
//            java.util.List<SysYParser.ExpContext> expList = ctx.exp();
//            if (expList != null && !expList.isEmpty()) {
//                for (SysYParser.ExpContext exp : expList) {
//                    visit(exp);
//                }
//            }
//        } else if (ctx.getChildCount() == 3 && isBinaryOperator(ctx.getChild(1).getText())) {
//            visit(ctx.getChild(0));
//            printWithIndent(" " + ctx.getChild(1).getText() + " ");
//            visit(ctx.getChild(2));
//        } else {
//            super.visitExp(ctx);
//        }
//        return null;
//    }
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
    private boolean isBinaryOperator(String op) {
        return op.equals("+") || op.equals("-") || op.equals("*") || op.equals("/") || op.equals("%") ||
                op.equals("=") || op.equals("==") || op.equals("!=") || op.equals("<") || op.equals(">") ||
                op.equals("<=") || op.equals(">=") || op.equals("&&") || op.equals("||");
    }

    // 假设的获取类型的方法，需要根据实际情况修改
    private String getTypeFromContext(SysYParser.VarDefContext ctx) {
        // 这里需要根据实际的语法规则来实现获取类型的逻辑
        return "int";
    }
}