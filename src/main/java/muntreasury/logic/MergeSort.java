package muntreasury.logic;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** A hand-written, stable merge sort. Runs in O(n log n) time. */
public final class MergeSort {
    private MergeSort() {
    }

    public static <T> void sort(List<T> list, Comparator<? super T> comparator) {
        if (list.size() < 2) {
            return;
        }
        List<T> sorted = mergeSort(new ArrayList<>(list), comparator);
        for (int i = 0; i < sorted.size(); i++) {
            list.set(i, sorted.get(i));
        }
    }

    private static <T> List<T> mergeSort(List<T> items, Comparator<? super T> comparator) {
        if (items.size() < 2) {
            return items;
        }
        int middle = items.size() / 2;
        List<T> left = mergeSort(new ArrayList<>(items.subList(0, middle)), comparator);
        List<T> right = mergeSort(new ArrayList<>(items.subList(middle, items.size())), comparator);
        return merge(left, right, comparator);
    }

    private static <T> List<T> merge(List<T> left, List<T> right, Comparator<? super T> comparator) {
        List<T> result = new ArrayList<>(left.size() + right.size());
        int i = 0;
        int j = 0;
        while (i < left.size() && j < right.size()) {
            // "<= 0" takes from the left first on ties, which keeps the sort stable
            if (comparator.compare(left.get(i), right.get(j)) <= 0) {
                result.add(left.get(i++));
            } else {
                result.add(right.get(j++));
            }
        }
        while (i < left.size()) {
            result.add(left.get(i++));
        }
        while (j < right.size()) {
            result.add(right.get(j++));
        }
        return result;
    }
}
