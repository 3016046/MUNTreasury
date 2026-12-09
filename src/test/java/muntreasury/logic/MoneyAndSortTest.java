package muntreasury.logic;

import muntreasury.model.Money;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class MoneyAndSortTest {
    @Test
    void parsesDollarAmountsIntoCents() {
        assertEquals(1250, Money.parse("12.50"));
        assertEquals(1250, Money.parse("12.5"));
        assertEquals(1200, Money.parse("$12"));
        assertEquals(123456, Money.parse("1,234.56"));
        assertEquals(10, Money.parse("0.10"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("12.345"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse("abc"));
        assertThrows(IllegalArgumentException.class, () -> Money.parse(""));
    }

    @Test
    void formatsCents() {
        assertEquals("$0.00", Money.format(0));
        assertEquals("$1,234.05", Money.format(123405));
        assertEquals("-$5.00", Money.format(-500));
        assertEquals("-0.07", Money.plain(-7));
    }

    @Test
    void mergeSortMatchesBuiltInSort() {
        Random random = new Random(42);
        for (int size = 0; size < 60; size++) {
            List<Integer> list = new ArrayList<>();
            for (int i = 0; i < size; i++) {
                list.add(random.nextInt(20));
            }
            List<Integer> expected = new ArrayList<>(list);
            expected.sort(Comparator.naturalOrder());
            MergeSort.sort(list, Comparator.naturalOrder());
            assertEquals(expected, list);
        }
    }

    @Test
    void csvEscaping() {
        assertEquals("plain", CsvExporter.escape("plain"));
        assertEquals("\"a, b\"", CsvExporter.escape("a, b"));
        assertEquals("\"say \"\"hi\"\"\"", CsvExporter.escape("say \"hi\""));
        assertEquals("'=1+1", CsvExporter.escape("=1+1"));
    }
}
