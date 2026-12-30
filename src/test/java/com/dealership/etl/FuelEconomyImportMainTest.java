package com.dealership.etl;

import com.dealership.etl.FuelEconomyImportMain.Arguments;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The command line of FuelEconomyImportMain (no database). */
class FuelEconomyImportMainTest {

    private static boolean valid(String... args) {
        return Arguments.parse(args).valid();
    }

    @Test
    void eachCommandTakesItsOwnWordsAndOptions() {
        assertTrue(valid("import", "key"));
        assertTrue(valid("import", "key", "--years", "2023,2024", "--manifest", "m.json"));
        assertTrue(valid("candidates", "c001"));
        assertTrue(valid("candidates", "c001", "--search", "civic sedan", "--all", "--limit", "10"));
        assertTrue(valid("propose", "c001", "12", "RESEARCHER", "A Name", "--trim-coverage", "t", "--engine", "e"));
        assertTrue(valid("propose", "c001", "12", "OWNER", "A Name", "--trim-coverage", "t", "--engine", "e",
                "--drivetrain-resolution", "d", "--transmission-resolution", "x"));
    }

    @Test
    void anythingElseIsAUsageError() {
        assertFalse(valid());
        assertFalse(valid("import"));
        assertFalse(valid("import", "key", "--search", "x"), "an option of another command");
        assertFalse(valid("candidates", "c001", "c002"));
        assertFalse(valid("propose", "c001", "12", "RESEARCHER", "A Name", "--engine", "e"), "notes are required");
        assertFalse(valid("approve", "1"), "approval is the OWNER's, in SQL");
        assertThrows(IllegalArgumentException.class, () -> Arguments.parse(new String[] {"import", "k", "--yaers"}));
        assertThrows(IllegalArgumentException.class, () -> Arguments.parse(new String[] {"import", "k", "--years"}));
        assertThrows(IllegalArgumentException.class,
                () -> Arguments.parse(new String[] {"import", "k", "--years", "1", "--years", "2"}));
    }

    @Test
    void optionValuesAreKeptWhole() {
        Arguments a = Arguments.parse(new String[] {"candidates", "c001", "--search", "Civic 4Dr", "--all"});
        assertEquals(Map.of("--search", "Civic 4Dr", "--all", "true"), a.options());
    }

    @Test
    void yearsAreACommaSeparatedList() {
        assertEquals(Set.of(2023, 2024), FuelEconomyImportMain.years("2024, 2023"));
        assertEquals(Set.of(), FuelEconomyImportMain.years(null));
        assertThrows(NumberFormatException.class, () -> FuelEconomyImportMain.years("2024,MY2023"));
    }
}
