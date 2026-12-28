package com.gathin.tvhome;

import java.util.List;
import java.util.function.Function;

/** Restore the chosen card on startup, or step from it after an explicit navigation request. */
final class ManualPreview {
    private ManualPreview() {}

    static <T> int start(List<T> cards, Function<T, String> identity, String chosen, int step) {
        if (cards.isEmpty()) return 0;
        if (chosen != null) {
            for (int i = 0; i < cards.size(); i++) {
                if (chosen.equals(identity.apply(cards.get(i)))) return Math.floorMod(i + step, cards.size());
            }
        }
        return step < 0 ? cards.size() - 1 : 0;
    }
}
