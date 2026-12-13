package io.daobab.statement.condition;

/**
 * A comparison operator of a where/having condition; its {@link #toString()} is the SQL fragment rendered
 * between the column and the value.
 *
 * @author Klaudiusz Wojtkowiak, (C) Elephant Software
 */
public enum Operator {


    /**
     * Equality ({@code =}).
     */
    EQ(" = "),
    /** Inequality ({@code <>}). */
    NOT_EQ(" <> "),
    /** Greater than ({@code >}). */
    GT(" > "),
    /** Greater than or equal ({@code >=}). */
    GTEQ(" >= "),
    /** Less than ({@code <}). */
    LT(" < "),
    /** Less than or equal ({@code <=}). */
    LTEQ(" <= "),
    /** Membership ({@code IN}): the value must be one of the following. */
    IN(" in "),
    /** Non-membership ({@code NOT IN}): the value must not be one of the following. */
    NOT_IN(" not in "),
    /** Not null ({@code IS NOT NULL}). */
    NOT_NULL(" is not NULL "),
    /** Null ({@code IS NULL}). */
    IS_NULL(" is NULL "),

    /** Pattern match ({@code LIKE}). */
    LIKE(" LIKE "),

    /** Negated pattern match ({@code NOT LIKE}). */
    NOT_LIKE(" NOT LIKE ");


    private final String text;

    Operator(final String text) {
        this.text = text;
    }

    /**
     * The SQL fragment for this operator (e.g. {@code " = "}).
     */
    @Override
    public String toString() {
        return text;
    }

    /**
     * The operator sent in a remote query: by its name ({@code LT}) or by its SQL text ({@code " < "}). Which of
     * them arrives depends on the JSON mapper of the transport - Jackson 3 writes an enum through its
     * {@code toString()} by default, while Jackson 2 wrote its name.
     *
     * @param remote the name or the SQL text of the operator
     * @return the operator
     * @throws IllegalArgumentException when no operator has such a name or text
     */
    public static Operator fromRemote(String remote) {
        if (remote == null) throw new IllegalArgumentException("No operator given");
        String trimmed = remote.trim();
        for (Operator operator : values()) {
            if (operator.name().equals(trimmed) || operator.text.trim().equalsIgnoreCase(trimmed)) {
                return operator;
            }
        }
        throw new IllegalArgumentException("No operator " + remote);
    }


    /**
     * Whether the operator compares against a collection of values ({@link #IN} or {@link #NOT_IN}).
     */
    public boolean isRelationCollectionBased() {
        return Operator.IN.equals(this)
                || Operator.NOT_IN.equals(this);
    }

    /**
     * The complementary operator: {@code NOT (x = v)} is {@code x <> v}, {@code NOT (x > v)} is {@code x <= v},
     * {@code NOT (x IN (...))} is {@code x NOT IN (...)}, and so on. As in SQL, a null value matches neither an
     * operator nor its complement - except for {@link #IS_NULL} and {@link #NOT_NULL}, one of which it always matches.
     */
    public Operator negated() {
        return switch (this) {
            case EQ -> NOT_EQ;
            case NOT_EQ -> EQ;
            case GT -> LTEQ;
            case GTEQ -> LT;
            case LT -> GTEQ;
            case LTEQ -> GT;
            case IN -> NOT_IN;
            case NOT_IN -> IN;
            case NOT_NULL -> IS_NULL;
            case IS_NULL -> NOT_NULL;
            case LIKE -> NOT_LIKE;
            case NOT_LIKE -> LIKE;
        };
    }
}
