package de.notjan.bot.modules.tempvoice;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

final class TempVoiceNames {

    static final int MAX_LENGTH = 100;
    static final String DEFAULT_PATTERN = "🔊 {user.name}";
    private static final String FALLBACK = "Sprachkanal";

    private TempVoiceNames() {
    }

    static String render(String pattern, String displayName, String username, int number) {
        String filled = pattern
                .replace("{number}", String.valueOf(number))
                .replace("{user.tag}", username)
                .replace("{user.name}", displayName);
        return clean(filled);
    }

    static String clean(String value) {
        String name = value.replaceAll("\\s+", " ").strip();
        if (name.isEmpty()) {
            return FALLBACK;
        }
        if (name.length() <= MAX_LENGTH) {
            return name;
        }
        int end = Character.isHighSurrogate(name.charAt(MAX_LENGTH - 1)) ? MAX_LENGTH - 1 : MAX_LENGTH;
        return name.substring(0, end).strip();
    }

    static int nextNumber(Collection<Integer> used) {
        Set<Integer> taken = new HashSet<>(used);
        int number = 1;
        while (taken.contains(number)) {
            number++;
        }
        return number;
    }
}
