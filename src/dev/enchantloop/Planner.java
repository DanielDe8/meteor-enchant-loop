package dev.enchantloop;

import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

final class Planner {
    enum Action { Buy, Pause, Stop, Limit, NoOffers }
    record Offer(int slot, int required, boolean wanted, int level) {
        int lapis() { return slot + 1; }
    }
    record Plan(Action action, Offer offer) {}

    // Never reroll past a wanted clue just because a different offer is cheaper.
    static Plan choose(List<Offer> offers, int xp, int lapis, int misses, int limit) {
        boolean target = offers.stream().anyMatch(Offer::wanted);
        Offer best = null, cheapest = null;
        for (Offer o : offers) {
            if (o.wanted != target) continue;
            if (cheapest == null || o.required < cheapest.required) cheapest = o;
            if (o.required > xp || o.lapis() > lapis) continue;
            if (best == null || better(o, best)) best = o;
        }
        if (cheapest == null) return new Plan(Action.NoOffers, null);
        if (!target && limit > 0 && misses >= limit) return new Plan(Action.Limit, null);
        if (best != null) return new Plan(Action.Buy, best);
        if (target) return new Plan(Action.Stop, cheapest);
        Offer next = null;
        for (Offer o : offers) {
            if (o.lapis() <= lapis && (next == null || o.required < next.required)) next = o;
        }
        return next == null ? new Plan(Action.Stop, cheapest) : new Plan(Action.Pause, next);
    }

    private static boolean better(Offer a, Offer b) {
        if (a.wanted && a.level != b.level) return a.level > b.level;
        return a.slot < b.slot;
    }

    // Detect setting edits against the full snapshot, but match only this item's table targets.
    record Targets<T>(Set<T> selected, Set<T> eligible) {
        static <T> Targets<T> forItem(Set<T> settings, Predicate<T> available) {
            var selected = Set.copyOf(settings);
            return new Targets<>(selected, selected.stream().filter(available).collect(Collectors.toUnmodifiableSet()));
        }

        boolean requiresMultiple(boolean all) {
            return all && eligible.size() > 1;
        }

        boolean keep(int matches, boolean all) {
            return matches > 0 && (!all || matches == eligible.size());
        }
    }
}
