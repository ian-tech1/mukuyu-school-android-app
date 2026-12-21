package com.mukuyujuniorschool.portal.learners;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure parser for the portal "paste a spreadsheet" learner import,
 * offline edition. One learner per line, tab/comma/semicolon
 * separated (spreadsheet paste is tab separated; CSV files use
 * commas, quoted fields supported):
 *
 * <pre>Full name, Gender (MALE/FEMALE), Admission number (optional),
 * Roll number (optional)</pre>
 *
 * A header row naming the columns (name / gender or sex / admission /
 * roll or no.) is recognised and may reorder the columns. Grade and
 * stream are chosen once for the whole paste in the UI, exactly as
 * the portal import targets the selected class.
 *
 * <p>Fail-closed: every bad line is reported with its line number and
 * NOTHING is imported when any line fails (the repository re-checks
 * duplicates against the device inside the same transaction).
 * Spreadsheet formula cells (a name or admission number starting with
 * =, + or @) are rejected rather than stored, so an exported roster
 * can never execute them. Duplicate names+gender or admission numbers
 * inside the paste are errors, never silently merged. JVM unit-tested.
 */
public final class LearnerImportParser {
    /** One paste is one class; refuse runaway pastes honestly. */
    public static final int MAX_ROWS = 200;

    public static final class Row {
        public int line;
        public String fullName;
        public String gender;
        /** Null when blank: the server assigns on sync, as in register. */
        public String admissionNumber;
        /** Null when blank: the repository assigns the next roll. */
        public Integer roll;
    }

    public static final class Result {
        public final List<Row> rows = new ArrayList<Row>();
        public final List<String> errors = new ArrayList<String>();
        public boolean ok() { return errors.isEmpty() && !rows.isEmpty(); }
    }

    private LearnerImportParser() { }

    public static Result parse(String text) {
        Result result = new Result();
        if (text == null || text.trim().isEmpty()) {
            result.errors.add("Paste at least one learner line first.");
            return result;
        }
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n')
                .split("\n", -1);
        // Column indices; defaults are the documented order.
        int nameCol = 0, genderCol = 1, admissionCol = 2, rollCol = 3;
        boolean headerChecked = false;
        Set<String> seenNameGender = new HashSet<String>();
        Set<String> seenAdmission = new HashSet<String>();
        Set<Integer> seenRoll = new HashSet<Integer>();
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            if (raw.trim().isEmpty()) continue;
            List<String> cells = splitCells(raw);
            if (!headerChecked) {
                headerChecked = true;
                int[] header = headerColumns(cells);
                if (header != null) {
                    nameCol = header[0];
                    genderCol = header[1];
                    admissionCol = header[2];
                    rollCol = header[3];
                    continue;
                }
            }
            int lineNo = i + 1;
            if (result.rows.size() + result.errors.size() >= MAX_ROWS) {
                result.errors.add("Line " + lineNo + ": paste is limited to "
                        + MAX_ROWS + " learners at a time. Split it into "
                        + "smaller pastes; nothing was imported.");
                break;
            }
            Row row = new Row();
            row.line = lineNo;
            row.fullName = cell(cells, nameCol);
            String genderRaw = cell(cells, genderCol);
            String admissionRaw = cell(cells, admissionCol);
            String rollRaw = cell(cells, rollCol);
            String problem = validate(row, genderRaw, admissionRaw, rollRaw);
            if (problem != null) {
                result.errors.add("Line " + lineNo + ": " + problem);
                continue;
            }
            String nameKey = LearnerValidation.normalisedName(row.fullName)
                    + "|" + row.gender;
            if (!seenNameGender.add(nameKey)) {
                result.errors.add("Line " + lineNo + ": " + row.fullName
                        + " (" + row.gender + ") appears twice in this "
                        + "paste. Remove the duplicate; nothing was imported.");
                continue;
            }
            if (row.admissionNumber != null
                    && !seenAdmission.add(row.admissionNumber)) {
                result.errors.add("Line " + lineNo + ": admission number "
                        + row.admissionNumber + " appears twice in this "
                        + "paste. Nothing was imported.");
                continue;
            }
            if (row.roll != null && !seenRoll.add(row.roll)) {
                result.errors.add("Line " + lineNo + ": roll number "
                        + row.roll + " appears twice in this paste. "
                        + "Nothing was imported.");
                continue;
            }
            result.rows.add(row);
        }
        if (result.rows.isEmpty() && result.errors.isEmpty()) {
            result.errors.add("No learner lines found in the paste.");
        }
        return result;
    }

    private static String validate(Row row, String genderRaw,
                                   String admissionRaw, String rollRaw) {
        if (row.fullName.isEmpty()) return "learner name is required.";
        if (isFormulaCell(row.fullName)) {
            return "name starts with a spreadsheet formula character "
                    + "(=, + or @) and cannot be imported.";
        }
        if (row.fullName.length() > 160) return "learner name is too long.";
        row.fullName = row.fullName.toUpperCase(Locale.US);
        String gender = genderRaw.trim().toUpperCase(Locale.US);
        if ("M".equals(gender) || "BOY".equals(gender)) gender = "MALE";
        if ("F".equals(gender) || "GIRL".equals(gender)) gender = "FEMALE";
        if (!"MALE".equals(gender) && !"FEMALE".equals(gender)) {
            return "gender must be MALE or FEMALE (found \""
                    + genderRaw.trim() + "\").";
        }
        row.gender = gender;
        if (isFormulaCell(admissionRaw)) {
            return "admission number starts with a spreadsheet formula "
                    + "character (=, + or @) and cannot be imported.";
        }
        try {
            row.admissionNumber =
                    LearnerValidation.normaliseAdmissionNumber(admissionRaw);
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
        String rollText = rollRaw.trim();
        if (!rollText.isEmpty()) {
            try {
                // Spreadsheet paste often renders rolls as "7.0".
                double value = Double.parseDouble(rollText);
                if (value != Math.floor(value) || value < 1 || value > 10000) {
                    return "roll number must be a whole number, 1 or higher.";
                }
                row.roll = Integer.valueOf((int) value);
            } catch (NumberFormatException e) {
                return "roll number \"" + rollText + "\" is not a number.";
            }
        }
        return null;
    }

    static boolean isFormulaCell(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) return false;
        char first = trimmed.charAt(0);
        return first == '=' || first == '+' || first == '@'
                || Character.isISOControl(first);
    }

    /**
     * Split one line on tabs if present (spreadsheet paste), else on
     * commas/semicolons with double-quote support (CSV). A single
     * column line stays a single cell so validation can say why.
     */
    static List<String> splitCells(String line) {
        List<String> cells = new ArrayList<String>();
        if (line.indexOf('\t') >= 0) {
            for (String part : line.split("\t", -1)) {
                cells.add(unquote(part.trim()));
            }
            return cells;
        }
        char delimiter = line.indexOf(';') >= 0 && line.indexOf(',') < 0
                ? ';' : ',';
        StringBuilder current = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < line.length() && line.charAt(i + 1) == '"') {
                        current.append('"');
                        i++;
                    } else {
                        quoted = false;
                    }
                } else {
                    current.append(c);
                }
            } else if (c == '"' && current.toString().trim().isEmpty()) {
                quoted = true;
                current.setLength(0);
            } else if (c == delimiter) {
                cells.add(current.toString().trim());
                current.setLength(0);
            } else {
                current.append(c);
            }
        }
        cells.add(current.toString().trim());
        return cells;
    }

    private static String unquote(String value) {
        if (value.length() >= 2 && value.startsWith("\"")
                && value.endsWith("\"")) {
            return value.substring(1, value.length() - 1)
                    .replace("\"\"", "\"").trim();
        }
        return value;
    }

    private static String cell(List<String> cells, int index) {
        if (index < 0 || index >= cells.size()) return "";
        String value = cells.get(index);
        return value == null ? "" : value.trim();
    }

    /**
     * Recognise a header row; returns {name, gender, admission, roll}
     * column indices (-1 = column absent) or null when the first line
     * is data. A header must name at least the name column.
     */
    private static int[] headerColumns(List<String> cells) {
        int name = -1, gender = -1, admission = -1, roll = -1;
        for (int i = 0; i < cells.size(); i++) {
            String label = cells.get(i).trim().toLowerCase(Locale.US)
                    .replaceAll("[^a-z]", "");
            if (label.equals("name") || label.equals("fullname")
                    || label.equals("learner") || label.equals("learnername")
                    || label.equals("student") || label.equals("studentname")) {
                name = i;
            } else if (label.equals("gender") || label.equals("sex")) {
                gender = i;
            } else if (label.equals("admission") || label.equals("admissionno")
                    || label.equals("admissionnumber") || label.equals("adm")
                    || label.equals("admno")) {
                admission = i;
            } else if (label.equals("roll") || label.equals("rollno")
                    || label.equals("rollnumber") || label.equals("no")
                    || label.equals("number")) {
                roll = i;
            }
        }
        // Require the name column plus at least one more recognised
        // column, so a first learner literally called "Learner ..."
        // or "Student ..." is data, not a header.
        if (name < 0 || (gender < 0 && admission < 0 && roll < 0)) {
            return null;
        }
        return new int[]{name, gender, admission, roll};
    }
}
