package com.dealership.etl;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.Month;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Transforms fueleconomy.gov's {@code vehicles.csv} rows into records as the source gave them. Pure: no database, no
 * files. It decides nothing about any CarMatch configuration.
 * <ul>
 *   <li><b>Powertrain</b> comes only from {@code atvType}, {@code fuelType1} and {@code fuelType2} (the source's own
 *       classification), never from names. A row that fits none of the four classes exactly stays unclassified
 *       (NULL) and gets no measures. Mild hybrids follow EPA's {@code atvType = Hybrid} (owner, 2026-12-30);
 *       {@code eng_dscr} goes into the evidence.</li>
 *   <li><b>Drivetrain and transmission</b> are normalised only when the text is unambiguous; otherwise NULL (a
 *       mapping then needs a written resolution). Transmissions are MANUAL, AUTOMATIC or CVT; nothing becomes DCT.
 *       The gear count is not stored: it stays in the raw row and is shown by the candidates list.</li>
 *   <li><b>Values</b> are kept as the exact text the source gave (a {@link BigDecimal} of that text). A 0 or a blank
 *       means "not given" and becomes no row. Fields the research did not define (PHEV {@code range},
 *       {@code cityE}/{@code highwayE}/{@code combE} for PHEVs, {@code rangeCity}/{@code rangeHwy}) are not stored
 *       (owner, 2026-12-30); they stay in the raw row.</li>
 *   <li><b>Surprises refuse the file</b> ({@link IllegalStateException}): a header that is not exactly the 84 known
 *       columns, a row of the wrong width, a duplicate id, a fractional or non-numeric label figure, an unreadable
 *       date. The understanding of the file would be wrong, so nothing is imported.</li>
 * </ul>
 */
final class FuelEconomyGovVehicles {

    /** The 84 columns of the 2026-11-20 file, checked as a set; any difference refuses the file. */
    static final Set<String> COLUMNS = Set.of(
            "barrels08", "barrelsA08", "charge120", "charge240", "city08", "city08U", "cityA08", "cityA08U",
            "cityCD", "cityE", "cityUF", "co2", "co2A", "co2TailpipeAGpm", "co2TailpipeGpm", "comb08", "comb08U",
            "combA08", "combA08U", "combE", "combinedCD", "combinedUF", "cylinders", "displ", "drive", "engId",
            "eng_dscr", "feScore", "fuelCost08", "fuelCostA08", "fuelType", "fuelType1", "ghgScore", "ghgScoreA",
            "highway08", "highway08U", "highwayA08", "highwayA08U", "highwayCD", "highwayE", "highwayUF", "hlv",
            "hpv", "id", "lv2", "lv4", "make", "model", "mpgData", "phevBlended", "pv2", "pv4", "range", "rangeCity",
            "rangeCityA", "rangeHwy", "rangeHwyA", "trany", "UCity", "UCityA", "UHighway", "UHighwayA", "VClass",
            "year", "youSaveSpend", "baseModel", "guzzler", "trans_dscr", "tCharger", "sCharger", "atvType",
            "fuelType2", "rangeA", "evMotor", "mfrCode", "c240Dscr", "charge240b", "c240bDscr", "createdOn",
            "modifiedOn", "startStop", "phevCity", "phevHwy", "phevComb");

    private static final Set<String> GASOLINE_FUELS = Set.of("Regular Gasoline", "Midgrade Gasoline",
            "Premium Gasoline");

    /** One measure row: the exact source text as a number, the field it came from and its unit. */
    record Value(String measure, String cycle, BigDecimal value, String sourceField, String sourceUnit) {
    }

    /** One vehicle row. {@code powertrain}, {@code drivetrain}, {@code transmission}, {@code cylinders} may be null. */
    record Vehicle(String externalId, int modelYear, String mfrCode, String modelTypeIndex, String make,
                   String model, String powertrain, String powertrainEvidence, String drivetrain,
                   String transmission, Integer cylinders, LocalDate sourceModifiedOn, Map<String, String> raw,
                   List<Value> values, List<String> notGiven) {

        boolean mildHybrid() {
            return "CONVENTIONAL_HYBRID".equals(powertrain)
                    && raw.get("eng_dscr").toLowerCase(Locale.ROOT).contains("mild hybrid");
        }
    }

    private FuelEconomyGovVehicles() {
    }

    /**
     * Every data row of the file, in file order.
     *
     * @param lines the file's lines, header first
     */
    static List<Vehicle> parse(List<String> lines) {
        if (lines.isEmpty()) {
            throw new IllegalStateException("vehicles.csv is empty");
        }
        List<String> header = CsvLine.split(lines.get(0));
        Set<String> seen = new LinkedHashSet<>(header);
        if (seen.size() != header.size() || !seen.equals(COLUMNS)) {
            Set<String> missing = new LinkedHashSet<>(COLUMNS);
            missing.removeAll(seen);
            Set<String> unknown = new LinkedHashSet<>(seen);
            unknown.removeAll(COLUMNS);
            throw new IllegalStateException("vehicles.csv columns differ from the 84 known ones (missing " + missing
                    + ", unknown " + unknown + ", " + (header.size() - seen.size()) + " repeated). Not imported: "
                    + "the meaning of the file must be checked first.");
        }
        List<Vehicle> vehicles = new ArrayList<>();
        Set<String> ids = new LinkedHashSet<>();
        for (int i = 1; i < lines.size(); i++) {
            if (lines.get(i).isEmpty()) {
                continue;
            }
            List<String> cells = CsvLine.split(lines.get(i));
            if (cells.size() != header.size()) {
                throw new IllegalStateException("vehicles.csv line " + (i + 1) + " has " + cells.size()
                        + " values, not " + header.size());
            }
            Map<String, String> row = new LinkedHashMap<>();
            for (int c = 0; c < header.size(); c++) {
                row.put(header.get(c), cells.get(c));
            }
            Vehicle v = vehicle(row, i + 1);
            if (!ids.add(v.externalId())) {
                throw new IllegalStateException("vehicles.csv line " + (i + 1) + ": id " + v.externalId()
                        + " appears twice");
            }
            vehicles.add(v);
        }
        return vehicles;
    }

    static Vehicle vehicle(Map<String, String> row, int line) {
        String where = "vehicles.csv line " + line + " (id " + row.get("id") + ")";
        String id = required(row, "id", where);
        int year = wholeNumber(required(row, "year", where), "year", where);
        if (year < 1984 || year > 2100) {
            throw new IllegalStateException(where + ": model year " + year + " out of range");
        }
        String powertrain = powertrain(row);
        List<Value> values = new ArrayList<>();
        List<String> notGiven = new ArrayList<>();
        if (powertrain != null) {
            for (Field f : FIELDS.get(powertrain)) {
                String text = row.get(f.column()).strip();
                if (text.isEmpty() || isZero(text)) {
                    notGiven.add(f.column());
                    continue;
                }
                values.add(new Value(f.measure(), f.cycle(), number(text, f, where), f.column(), f.unit()));
            }
        }
        return new Vehicle(id, year, blankToNull(row.get("mfrCode")), blankToNull(row.get("engId")),
                required(row, "make", where), required(row, "model", where), powertrain, evidence(row),
                drivetrain(row.get("drive")), transmission(row.get("trany")), cylinders(row.get("cylinders"), where),
                date(required(row, "modifiedOn", where), where), Collections.unmodifiableMap(row),
                List.copyOf(values), List.copyOf(notGiven));
    }

    // --- Powertrain ---

    /** The approved rule table (owner, 2026-12-30); anything else is unclassified (null). */
    static String powertrain(Map<String, String> row) {
        String atv = row.get("atvType");
        String fuel1 = row.get("fuelType1");
        String fuel2 = row.get("fuelType2");
        boolean gasoline = GASOLINE_FUELS.contains(fuel1);
        if (atv.isEmpty() && gasoline && fuel2.isEmpty()) {
            return "GASOLINE";
        }
        if (atv.equals("Hybrid") && gasoline && fuel2.isEmpty()) {
            return "CONVENTIONAL_HYBRID";
        }
        if (atv.equals("EV") && fuel1.equals("Electricity") && fuel2.isEmpty()) {
            return "BEV";
        }
        if (atv.equals("Plug-in Hybrid") && gasoline && fuel2.equals("Electricity")) {
            return "PHEV";
        }
        return null;
    }

    /** The raw fields the classification read, quoted, plus {@code eng_dscr} (which shows mild hybrids). */
    static String evidence(Map<String, String> row) {
        return String.format("atvType='%s'; fuelType1='%s'; fuelType2='%s'; fuelType='%s'; eng_dscr='%s'",
                row.get("atvType"), row.get("fuelType1"), row.get("fuelType2"), row.get("fuelType"),
                row.get("eng_dscr"));
    }

    // --- Drivetrain and transmission ---

    /** Unambiguous drive text only; '4-Wheel or All-Wheel Drive', '2-Wheel Drive' and blank stay null. */
    static String drivetrain(String drive) {
        return switch (drive) {
            case "Front-Wheel Drive" -> "FWD";
            case "Rear-Wheel Drive" -> "RWD";
            case "All-Wheel Drive" -> "AWD";
            case "4-Wheel Drive", "Part-time 4-Wheel Drive" -> "FOUR_WD";
            default -> null;
        };
    }

    private static final Pattern MANUAL = Pattern.compile("Manual (\\d+)-spd( Doubled)?");
    private static final Pattern AUTOMATIC_OLD = Pattern.compile("Automatic (\\d+)-spd");
    private static final Pattern AUTOMATIC_SELECT = Pattern.compile("Automatic \\(S(\\d+)\\)");
    private static final Pattern AUTOMATIC_TWO_SPEED = Pattern.compile("Automatic \\(A(2)\\)");
    private static final Pattern CVT = Pattern.compile("Automatic \\(AV-S\\d+\\)|Automatic \\(variable gear ratios\\)");

    /**
     * MANUAL, AUTOMATIC or CVT when the text says so; null otherwise: single-speed {@code (A1)}, automated manuals
     * {@code (AM…)} (a dual-clutch or a single-clutch, not stated), {@code (L…)} (meaning unknown), blank, and any
     * shape not seen in the 2026-11-20 file.
     */
    static String transmission(String trany) {
        if (MANUAL.matcher(trany).matches()) {
            return "MANUAL";
        }
        if (AUTOMATIC_OLD.matcher(trany).matches() || AUTOMATIC_SELECT.matcher(trany).matches()
                || AUTOMATIC_TWO_SPEED.matcher(trany).matches()) {
            return "AUTOMATIC";
        }
        if (CVT.matcher(trany).matches()) {
            return "CVT";
        }
        return null;
    }

    /** The number of gears of a MANUAL or AUTOMATIC text (shown, never stored); null for anything else. */
    static Integer gears(String trany) {
        for (Pattern p : List.of(MANUAL, AUTOMATIC_OLD, AUTOMATIC_SELECT, AUTOMATIC_TWO_SPEED)) {
            Matcher m = p.matcher(trany);
            if (m.matches()) {
                return Integer.parseInt(m.group(1));
            }
        }
        return null;
    }

    /** A whole number of cylinders; blank (BEVs) and 'NA' are null. */
    static Integer cylinders(String text, String where) {
        String t = text.strip();
        if (t.isEmpty() || t.equals("NA")) {
            return null;
        }
        return wholeNumber(t, "cylinders", where);
    }

    // --- Values ---

    private record Field(String column, String measure, String cycle, String unit) {
    }

    private static final String MPG = "MPG";
    private static final String MPGE = "MPGe";
    private static final String KWH = "kWh/100 mi";
    private static final String MILES = "miles";

    private static List<Field> gasolineMpg() {
        return List.of(new Field("city08", "GASOLINE_MPG", "CITY", MPG),
                new Field("highway08", "GASOLINE_MPG", "HIGHWAY", MPG),
                new Field("comb08", "GASOLINE_MPG", "COMBINED", MPG));
    }

    /** What each class stores (owner, 2026-12-30). Units as the archived web-services page describes the fields. */
    private static final Map<String, List<Field>> FIELDS = Map.of(
            "GASOLINE", gasolineMpg(),
            "CONVENTIONAL_HYBRID", gasolineMpg(),
            "BEV", List.of(new Field("city08", "ELECTRIC_MPGE", "CITY", MPGE),
                    new Field("highway08", "ELECTRIC_MPGE", "HIGHWAY", MPGE),
                    new Field("comb08", "ELECTRIC_MPGE", "COMBINED", MPGE),
                    new Field("cityE", "ELECTRIC_KWH_PER_100MI", "CITY", KWH),
                    new Field("highwayE", "ELECTRIC_KWH_PER_100MI", "HIGHWAY", KWH),
                    new Field("combE", "ELECTRIC_KWH_PER_100MI", "COMBINED", KWH),
                    new Field("range", "ELECTRIC_RANGE_MI", "COMBINED", MILES)),
            "PHEV", List.of(new Field("city08", "GASOLINE_MPG", "CITY", MPG),
                    new Field("highway08", "GASOLINE_MPG", "HIGHWAY", MPG),
                    new Field("comb08", "GASOLINE_MPG", "COMBINED", MPG),
                    new Field("cityA08", "ELECTRIC_MPGE", "CITY", MPGE),
                    new Field("highwayA08", "ELECTRIC_MPGE", "HIGHWAY", MPGE),
                    new Field("combA08", "ELECTRIC_MPGE", "COMBINED", MPGE),
                    new Field("phevCity", "COMPOSITE_MPGE", "CITY", MPGE),
                    new Field("phevHwy", "COMPOSITE_MPGE", "HIGHWAY", MPGE),
                    new Field("phevComb", "COMPOSITE_MPGE", "COMBINED", MPGE),
                    new Field("rangeA", "ELECTRIC_RANGE_MI", "COMBINED", MILES)));

    /** The label figures that must be whole numbers (the V5 CHECK); kWh/100 mi keeps its decimals. */
    private static final Set<String> WHOLE_MEASURES = Set.of("GASOLINE_MPG", "ELECTRIC_MPGE", "COMPOSITE_MPGE");

    private static BigDecimal number(String text, Field f, String where) {
        BigDecimal value;
        try {
            value = new BigDecimal(text);
        } catch (NumberFormatException e) {
            throw new IllegalStateException(where + ": " + f.column() + " is not a number: '" + text + "'");
        }
        if (value.signum() < 0) {
            throw new IllegalStateException(where + ": " + f.column() + " is negative: " + text);
        }
        if (WHOLE_MEASURES.contains(f.measure()) && value.stripTrailingZeros().scale() > 0) {
            throw new IllegalStateException(where + ": " + f.column() + " = " + text + " is not a whole number; "
                    + "label MPG and MPGe are whole numbers, so the file is not understood");
        }
        return value;
    }

    private static boolean isZero(String text) {
        try {
            return new BigDecimal(text).signum() == 0;
        } catch (NumberFormatException e) {
            return false;                       // reported by number()
        }
    }

    // --- Helpers ---

    private static final Pattern DATE = Pattern.compile("[A-Z][a-z]{2} ([A-Z][a-z]{2}) (\\d{2}) \\d{2}:\\d{2}:\\d{2} "
            + "E[SD]T (\\d{4})");

    /** The calendar date of 'Tue Jan 01 00:00:00 EST 2013', as stated (no time-zone conversion). */
    static LocalDate date(String text, String where) {
        Matcher m = DATE.matcher(text);
        if (!m.matches()) {
            throw new IllegalStateException(where + ": modifiedOn is not a date the importer knows: '" + text + "'");
        }
        Month month = null;
        for (Month candidate : Month.values()) {
            if (candidate.name().substring(0, 3).equalsIgnoreCase(m.group(1))) {
                month = candidate;
            }
        }
        if (month == null) {
            throw new IllegalStateException(where + ": modifiedOn has an unknown month: '" + text + "'");
        }
        return LocalDate.of(Integer.parseInt(m.group(3)), month, Integer.parseInt(m.group(2)));
    }

    private static String required(Map<String, String> row, String column, String where) {
        String value = row.get(column);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(where + ": " + column + " is blank");
        }
        return value;
    }

    private static int wholeNumber(String text, String column, String where) {
        try {
            return Integer.parseInt(text.strip());
        } catch (NumberFormatException e) {
            throw new IllegalStateException(where + ": " + column + " is not a whole number: '" + text + "'");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }
}
