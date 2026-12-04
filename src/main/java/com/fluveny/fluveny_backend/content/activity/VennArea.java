package com.fluveny.fluveny_backend.content.activity;

/**
 * As três áreas do Diagrama de Venn (história 3.11): só o aluno gosta ({@code student}, "I like"),
 * os dois ({@code both}, "Both") e só Alex ({@code alex}, "Alex likes"). Nenhum dos dois é ficar
 * fora das áreas, no banco. No JSON a área é texto ({@link VennPlacement#area()}).
 */
public enum VennArea {
    STUDENT(VennArea.STUDENT_VALUE),
    BOTH(VennArea.BOTH_VALUE),
    ALEX(VennArea.ALEX_VALUE);

    /** O valor de {@link #STUDENT} no JSON. */
    public static final String STUDENT_VALUE = "student";

    /** O valor de {@link #BOTH} no JSON. */
    public static final String BOTH_VALUE = "both";

    /** O valor de {@link #ALEX} no JSON. */
    public static final String ALEX_VALUE = "alex";

    private final String value;

    VennArea(String value) {
        this.value = value;
    }

    /** O valor no JSON. */
    public String value() {
        return this.value;
    }

    /** A área do valor no JSON, ou {@code null} se ele não é uma das três. */
    public static VennArea of(String value) {
        for (VennArea area : values()) {
            if (area.value.equals(value)) {
                return area;
            }
        }
        return null;
    }

    /**
     * A área certa pelos dois gostos, ou {@code null} quando nenhum dos dois gosta (o item fica
     * fora das áreas).
     */
    public static VennArea of(boolean studentLikes, boolean alexLikes) {
        if (studentLikes && alexLikes) {
            return BOTH;
        }
        if (studentLikes) {
            return STUDENT;
        }
        return alexLikes ? ALEX : null;
    }
}
