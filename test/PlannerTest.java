package dev.enchantloop;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import static dev.enchantloop.Planner.*;
import static dev.enchantloop.Planner.Action.*;

public final class PlannerTest {
    private static void testTargets() {
        var settings = new HashSet<>(Set.of("efficiency", "sharpness"));
        var sword = Targets.forItem(settings, "sharpness"::equals);
        var pickaxe = Targets.forItem(settings, "efficiency"::equals);
        assert sword.eligible().equals(Set.of("sharpness")) && pickaxe.eligible().equals(Set.of("efficiency"));
        assert sword.selected().equals(settings) && pickaxe.selected().equals(settings);
        assert sword.keep(1, true) && sword.keep(1, false) && !sword.requiresMultiple(true);
        assert !sword.keep(0, false) && !sword.keep(0, true);
        var none = Targets.forItem(settings, key -> false);
        assert none.eligible().isEmpty() && !none.keep(0, true) && !none.keep(0, false);

        settings.add("unbreaking");
        assert !sword.selected().equals(settings);
        var mixed = Targets.forItem(settings, key -> !key.equals("efficiency"));
        assert mixed.eligible().equals(Set.of("sharpness", "unbreaking"));
        assert mixed.keep(1, false) && !mixed.keep(1, true) && mixed.keep(2, true);
        assert mixed.requiresMultiple(true) && !mixed.requiresMultiple(false);
        var book = Targets.forItem(settings, key -> true);
        assert book.eligible().equals(settings) && !book.keep(2, true) && book.keep(3, true);
    }

    public static void main(String[] args) {
        testTargets();
        var miss = new Offer(0, 5, false, 2);
        var high = new Offer(2, 30, true, 3);
        var low = new Offer(1, 12, true, 1);
        var target = List.of(miss, high);
        var both = List.of(miss, high, low);
        assert choose(target, 30, 3, 0, 0).equals(new Plan(Buy, high));
        assert choose(target, 29, 3, 0, 0).action() == Stop;
        assert choose(target, 30, 2, 0, 0).action() == Stop;
        assert choose(both, 12, 3, 0, 0).offer().equals(low);
        assert choose(both, 30, 3, 0, 0).offer().equals(high);
        assert choose(List.of(miss), 4, 1, 0, 0).equals(new Plan(Pause, miss));
        assert choose(List.of(miss), 0, 1, 0, 0).action() == Pause;
        assert choose(List.of(miss), 5, 1, 0, 0).action() == Buy;
        assert choose(List.of(miss), 8, 0, 0, 0).action() == Stop;
        assert choose(List.of(miss), 5, 1, 4, 4).action() == Limit;
        assert choose(target, 30, 3, 4, 4).action() == Buy;
        assert choose(List.of(), 30, 3, 4, 4).action() == NoOffers;
        int checks = 0;
        for (int mask = 0; mask < 8; mask++) for (int xp = 0; xp <= 31; xp++) for (int lapis = 0; lapis < 5; lapis++) {
            var offers = List.of(new Offer(0, 5, (mask & 1) != 0, 1),
                new Offer(1, 12, (mask & 2) != 0, 2), new Offer(2, 30, (mask & 4) != 0, 3));
            var p = choose(offers, xp, lapis, 0, 0);
            if (p.action() == Buy) {
                assert p.offer().required() <= xp && p.offer().lapis() <= lapis;
                assert p.offer().wanted() == (mask != 0);
                if (mask == 0) assert p.offer().slot() == 0;
            } else {
                for (Offer o : offers) if (mask == 0 || o.wanted()) assert o.required() > xp || o.lapis() > lapis;
            }
            checks++;
        }
        System.out.println("Planner tests passed, including " + checks + " XP/lapis/target combinations.");
    }
}
