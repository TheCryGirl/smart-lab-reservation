package lab;

import java.time.LocalDate;
import java.util.*;

/**
 * Pure, deterministic solver. One request selects at most one contiguous interval.
 * A certificate of optimality is returned only when the search tree is exhausted.
 */
final class AllocationSolver {
    private AllocationSolver() {}

    record Slot(long lab_id, long device_id, LocalDate day, int start_slot, int end_slot,
                int lost_pairs, int delay) {
        int length() { return end_slot - start_slot + 1; }
        boolean clashes(Slot other) {
            return lab_id == other.lab_id && day.equals(other.day)
                    && Slots.clashes(device_id, other.device_id)
                    && Slots.overlaps(start_slot, end_slot, other.start_slot, other.end_slot);
        }
    }

    // Each bit identifies a currently available consecutive two-period window.
    // A room booking can remove windows on multiple devices. A pair is charged once.
    record Option(Slot slot, BitSet lost) {}
    record Plan(List<Slot> assigned, int accepted, int periods, int lost_pairs, int delay) {}
    record Comparison(Plan sequential, Plan optimized, boolean exact, int nodes, int limit) {}

    static final Comparator<Option> EARLIEST = Comparator
            .comparing((Option o) -> o.slot.day)
            .thenComparingInt(o -> o.slot.start_slot)
            .thenComparingLong(o -> o.slot.lab_id)
            .thenComparingLong(o -> o.slot.device_id);
    static final Comparator<Option> PRESERVE = Comparator
            .comparingInt((Option o) -> o.slot.lost_pairs).thenComparing(EARLIEST);
    static final Comparator<Option> SOONEST = Comparator
            .comparingInt((Option o) -> o.slot.delay).thenComparing(PRESERVE);

    static Comparison compare(List<List<Option>> options, int limit) {
        var s = new Search(options, limit);
        Plan first = s.sequential();
        s.best = first;
        s.search(0, 0, 0, new BitSet(), 0);
        return new Comparison(first, s.best, !s.truncated, s.nodes, limit);
    }

    // Lexicographic objectives avoid an arbitrary conversion between people and periods.
    static boolean better(int count, int periods, int loss, int delay, Plan best) {
        if (count != best.accepted) return count > best.accepted;
        if (periods != best.periods) return periods > best.periods;
        if (loss != best.lost_pairs) return loss < best.lost_pairs;
        return delay < best.delay;
    }

    private static final class Search {
        final List<List<Option>> options;
        final Slot[] chosen;
        final int[] order;
        final int limit;
        Plan best;
        int nodes;
        boolean truncated;

        Search(List<List<Option>> rows, int limit) {
            this.options = rows.stream().map(r -> r.stream().sorted(PRESERVE).toList()).toList();
            this.limit = limit;
            this.chosen = new Slot[rows.size()];
            this.order = java.util.stream.IntStream.range(0, rows.size()).boxed()
                    .sorted(Comparator.comparingInt(i -> rows.get(i).size()))
                    .mapToInt(i -> i).toArray();
        }

        boolean fits(Slot candidate) {
            for (Slot old : chosen) if (old != null && old.clashes(candidate)) return false;
            return true;
        }

        // Retain the input order and the earliest feasible start as a reproducible baseline.
        Plan sequential() {
            var loss = new BitSet();
            int count = 0, periods = 0, delay = 0;
            for (int i = 0; i < chosen.length; i++) {
                var pick = options.get(i).stream().filter(o -> fits(o.slot)).min(EARLIEST);
                if (pick.isEmpty()) continue;
                var choice = pick.get();
                chosen[i] = choice.slot;
                count++;
                periods += choice.slot.length();
                delay += choice.slot.delay;
                loss.or(choice.lost);
            }
            Plan plan = snapshot(count, periods, loss.cardinality(), delay);
            Arrays.fill(chosen, null);
            return plan;
        }

        Plan snapshot(int count, int periods, int loss, int delay) {
            // Unassigned rows remain null, keeping both plans aligned with the original form.
            return new Plan(Collections.unmodifiableList(Arrays.asList(chosen.clone())),
                    count, periods, loss, delay);
        }

        void search(int depth, int count, int periods, BitSet loss, int delay) {
            if (nodes >= limit) { truncated = true; return; }
            nodes++;
            if (depth == order.length) {
                if (better(count, periods, loss.cardinality(), delay, best))
                    best = snapshot(count, periods, loss.cardinality(), delay);
                return;
            }
            // Ignore conflicts BETWEEN remaining rows to bound what can still be achieved.
            // All options of a given row have the same length. Loss and delay never decrease.
            int possible = count, upperPeriods = periods;
            for (int k = depth; k < order.length; k++) {
                for (var opt : options.get(order[k])) {
                    if (!fits(opt.slot)) continue;
                    possible++;
                    upperPeriods += opt.slot.length();
                    break;
                }
            }
            if (!better(possible, upperPeriods, loss.cardinality(), delay, best)) return;
            int row = order[depth];
            for (var opt : options.get(row)) {
                if (!fits(opt.slot)) continue;
                chosen[row] = opt.slot;
                BitSet next = (BitSet) loss.clone();
                next.or(opt.lost);
                search(depth + 1, count + 1, periods + opt.slot.length(), next, delay + opt.slot.delay);
                chosen[row] = null;
                if (truncated) return;
            }
            // A feasible request can still be left out if it blocks more than one later request.
            search(depth + 1, count, periods, loss, delay);
        }
    }
}
