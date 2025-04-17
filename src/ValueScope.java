import org.llvm4j.llvm4j.Value;
import java.util.HashMap;
import java.util.Map;

public class ValueScope {
    private final Map<String, Value> values = new HashMap<>();
    private final ValueScope parent;

    public ValueScope(ValueScope parent) {
        this.parent = parent;
    }

    public void declare(String name, Value value) {
        values.put(name, value);
    }

    public Value resolve(String name) {
        ValueScope current = this;
        while (current != null) {
            Value value = current.values.get(name);
            if (value != null) return value;
            current = current.parent;
        }
        return null;
    }

    public Value resolveCurrentScope(String name) {
        return values.get(name);
    }
}
