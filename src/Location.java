

abstract class Location {
    public abstract String toString();
}

class RegisterLocation extends Location {
    private final String register;

    public RegisterLocation(String register) {
        this.register = register;
    }

    @Override
    public String toString() {
        return register;
    }
}

class StackLocation extends Location {
    private final int offset;

    public StackLocation(int offset) {
        this.offset = offset;
    }

    @Override
    public String toString() {
        return offset + "(sp)";
    }
}

class GlobalLocation extends Location {
    private final String name;

    public GlobalLocation(String name) {
        this.name = name;
    }

    @Override
    public String toString() {
        return name;
    }
}