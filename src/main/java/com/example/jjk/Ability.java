package com.example.jjk;

import java.util.ArrayList;
import java.util.List;

public enum Ability {
    DISMANTLE("dismantle", "Dismantle", "sukuna"),
    CLEAVE("cleave", "Cleave", "sukuna"),
    MALEVOLENT_SHRINE("shrine", "Malevolent Shrine", "sukuna"),
    BLUE("blue", "Blue", "gojo"),
    RED("red", "Red", "gojo"),
    INFINITY("infinity", "Infinity", "gojo"),
    DIVINE_DOGS("dogs", "Divine Dogs", "tenshadows"),
    NUE("nue", "Nue", "tenshadows"),
    TOAD("toad", "Toad", "tenshadows");

    private final String key;
    private final String displayName;
    private final String character;

    Ability(String key, String displayName, String character) {
        this.key = key;
        this.displayName = displayName;
        this.character = character;
    }

    public String getKey() {
        return key;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getCharacter() {
        return character;
    }

    // Abilities that need a target in front of the player
    public boolean needsTarget() {
        return this == DIVINE_DOGS || this == NUE;
    }

    // Abilities for one character, in the order they unlock (declared order)
    public static List<Ability> forCharacter(String character) {
        List<Ability> list = new ArrayList<>();
        for (Ability a : values()) {
            if (a.character.equals(character)) {
                list.add(a);
            }
        }
        return list;
    }
}