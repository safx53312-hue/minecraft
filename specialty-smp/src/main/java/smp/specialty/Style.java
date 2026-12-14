package smp.specialty;

public enum Style {
    SWORD, AXE, CART, MACE, SPEAR, ELYTRA, TRIDENT;

    public String id() { return name().toLowerCase(java.util.Locale.ROOT); }

    public static Style parse(String s) {
        for (Style v : values()) if (v.id().equalsIgnoreCase(s)) return v;
        return null;
    }
}
