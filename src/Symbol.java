public class Symbol {
    private final String name;
    private Type type = null;
    private final int line;
    private final boolean isFunction;

    public Symbol(String name, Type type, int line, boolean isFunction) {
        this.name = name;
        this.type = type;
        this.line = line;
        this.isFunction = isFunction;
    }

    public String getName() { return name; }
    public Type getType() { return type; }
    public int getLine() { return line; }
    public boolean isFunction() { return isFunction; }

}
