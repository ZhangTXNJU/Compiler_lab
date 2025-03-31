import java.util.HashMap;
import java.util.Map;

public class Scope {
    private final Map<String, Symbol> symbols = new HashMap<>();
    private final Scope parent;

    public Scope(Scope parent) {
        this.parent = parent;
    }

    public void declare(Symbol symbol) {
        if (symbols.containsKey(symbol.getName())) {
            //ErrorHandler.reportError(ErrorType.REDEF_VAR, symbol.getLine(), symbol.getName());
        }
        symbols.put(symbol.getName(), symbol);
    }

    public Symbol resolve(String name) {
        Scope current = this;
        while (current != null) {
            Symbol symbol = current.symbols.get(name);
            if (symbol != null) return symbol;
            current = current.parent;
        }
        return null;
    }

    public Symbol resolveCurrentScope(String name) {
        return symbols.get(name);
    }
    
}
