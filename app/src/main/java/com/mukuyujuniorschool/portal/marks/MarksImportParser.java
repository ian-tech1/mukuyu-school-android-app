package com.mukuyujuniorschool.portal.marks;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Pure parser/matcher for the portal spreadsheet marks import,
 * offline edition. One learner per line, tab/comma/semicolon
 * separated:
 *
 * <pre>Admission number or full name, Score</pre>
 *
 * A header row (admission/name + score/mark) is recognised. Scores
 * accept a percentage (43) or obtained/maximum (30/70), validated by
 * {@link MarksCalculator#parseScore}; a blank score is a missing
 * mark — the line is skipped and counted, never imported as zero and
 * never clearing an existing mark.
 *
 * <p>Fail-closed: an unknown admission number/name, an ambiguous
 * name (two learners in the class share it), a duplicated learner,
 * an out-of-range score or a spreadsheet formula cell (=, +, @)
 * reports its line number and NOTHING is imported. Matching is
 * against the current sheet's class only, so an import can never
 * write marks for a learner outside the selected grade/stream; the
 * repository re-checks membership, locks, deadline and assignment
 * inside the save transaction. JVM unit-tested.
 */
public final class MarksImportParser {
    public static final int MAX_ROWS = 500;

    /** One learner on the current sheet the import may match. */
    public static final class RosterEntry {
        public final String learnerId;
        public final String fullName;
        public final String admissionNumber;
        public RosterEntry(String learnerId, String fullName,
                           String admissionNumber) {
            this.learnerId = learnerId;
            this.fullName = fullName;
            this.admissionNumber = admissionNumber;
        }
    }

    public static final class Result {
        /** Matched, validated entries ready for the atomic save. */
        public final List<MarksRepository.Entry> entries =
                new ArrayList<MarksRepository.Entry>();
        public final List<String> errors = new ArrayList<String>();
        /** Lines with a blank score: missing, left unchanged. */
        public int skippedMissing;
        public boolean ok() { return errors.isEmpty() && !entries.isEmpty(); }
    }

    private MarksImportParser() { }

    public static Result parse(String text, List<RosterEntry> roster) {
        Result result = new Result();
        if (text == null || text.trim().isEmpty()) {
            result.errors.add("Paste at least one marks line first.");
            return result;
        }
        if (roster == null || roster.isEmpty()) {
            result.errors.add("Choose a class with learners on this "
                    + "device before importing marks.");
            return result;
        }
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n')
                .split("\n", -1);
        int keyCol = 0, scoreCol = 1;
        boolean headerChecked = false;
        Set<String> seenLearners = new HashSet<String>();
        int dataLines = 0;
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i];
            if (raw.trim().isEmpty()) continue;
            List<String> cells = splitCells(raw);
            if (!headerChecked) {
                headerChecked = true;
                int[] header = headerColumns(cells);
                if (header != null) {
                    keyCol = header[0];
                    scoreCol = header[1];
                    continue;
                }
            }
            int lineNo = i + 1;
            if (++dataLines > MAX_ROWS) {
                result.errors.add("Line " + lineNo + ": import is limited "
                        + "to " + MAX_ROWS + " lines at a time. Nothing "
                        + "was imported.");
                break;
            }
            String key = cell(cells, keyCol);
            String scoreText = cell(cells, scoreCol);
            if (key.isEmpty()) {
                result.errors.add("Line " + lineNo
                        + ": admission number or learner name is required.");
                continue;
            }
            if (isFormulaCell(key) || isFormulaCell(scoreText)) {
                result.errors.add("Line " + lineNo + ": spreadsheet "
                        + "formula cells (=, +, @) cannot be imported. "
                        + "Paste values only.");
                continue;
            }
            if (scoreText.trim().isEmpty()) {
                // Blank = missing, skipped before matching: a blank
                // line for an unknown/inactive learner must not abort
                // importing the real marks. Never zero, never a clear.
                result.skippedMissing++;
                continue;
            }
            RosterEntry match = match(roster, key);
            if (match == null) {
                result.errors.add("Line " + lineNo + ": \"" + key
                        + "\" does not match one learner in this class "
                        + "on this device. Check the admission number or "
                        + "name; nothing was imported.");
                continue;
            }
            try {
                MarksCalculator.parseScore(scoreText);
            } catch (IllegalArgumentException e) {
                result.errors.add("Line " + lineNo + " (" + match.fullName
                        + "): " + e.getMessage());
                continue;
            }
            if (!seenLearners.add(match.learnerId)) {
                result.errors.add("Line " + lineNo + ": " + match.fullName
                        + " appears twice in this import. Remove the "
                        + "duplicate; nothing was imported.");
                continue;
            }
            result.entries.add(new MarksRepository.Entry(
                    match.learnerId, scoreText.trim()));
        }
        if (result.entries.isEmpty() && result.errors.isEmpty()) {
            result.errors.add(result.skippedMissing > 0
                    ? "Every line had a blank score, so there is nothing "
                            + "to import. Blank means missing, never zero."
                    : "No marks lines found in the paste.");
        }
        return result;
    }

    /**
     * Admission number wins (exact, case-insensitive); otherwise a
     * normalised full name that matches exactly one learner in the
     * class. Ambiguous names match nobody (fail-closed).
     */
    private static RosterEntry match(List<RosterEntry> roster, String key) {
        String wantedAdmission = key.trim().toUpperCase(Locale.US);
        RosterEntry admissionMatch = null;
        for (RosterEntry entry : roster) {
            if (entry.admissionNumber != null
                    && wantedAdmission.equals(entry.admissionNumber.trim()
                            .toUpperCase(Locale.US))) {
                if (admissionMatch != null) return null; // ambiguous: fail closed
                admissionMatch = entry;
            }
        }
        if (admissionMatch != null) return admissionMatch;
        String wantedName = normalisedName(key);
        RosterEntry found = null;
        for (RosterEntry entry : roster) {
            if (wantedName.equals(normalisedName(entry.fullName))) {
                if (found != null) return null;
                found = entry;
            }
        }
        return found;
    }

    static String normalisedName(String name) {
        return (name == null ? "" : name.trim()).toUpperCase(Locale.US)
                .replaceAll("\\s+", " ");
    }

    static boolean isFormulaCell(String value) {
        String trimmed = value == null ? "" : value.trim();
        if (trimmed.isEmpty()) return false;
        char first = trimmed.charAt(0);
        return first == '=' || first == '+' || first == '@'
                || Character.isISOControl(first);
    }

    /** Same cell rules as the learner import: tabs, else CSV quoting. */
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

    /** {key, score} indices when the first line is a header, else null. */
    private static int[] headerColumns(List<String> cells) {
        int key = -1, score = -1;
        for (int i = 0; i < cells.size(); i++) {
            String label = cells.get(i).trim().toLowerCase(Locale.US)
                    .replaceAll("[^a-z]", "");
            if (label.equals("admission") || label.equals("admissionno")
                    || label.equals("admissionnumber") || label.equals("adm")
                    || label.equals("admno") || label.equals("name")
                    || label.equals("fullname") || label.equals("learner")
                    || label.equals("learnername")) {
                key = i;
            } else if (label.equals("score") || label.equals("mark")
                    || label.equals("marks") || label.equals("percentage")
                    || label.equals("percent")) {
                score = i;
            }
        }
        if (key < 0 || score < 0) return null;
        return new int[]{key, score};
    }
}
