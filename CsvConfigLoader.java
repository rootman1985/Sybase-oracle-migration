package fr.migration;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class CsvConfigLoader {

    private static final int LEGACY_FIELD_COUNT = 9;
    private static final int FIELD_COUNT = 10;

    private CsvConfigLoader() {
    }

    public static List<TableConfig> load() throws Exception {
        String external = System.getProperty("migration.mapping");
        InputStream in = (external != null && !external.trim().isEmpty())
                ? new FileInputStream(external)
                : CsvConfigLoader.class.getResourceAsStream("/column-mappings.csv");

        if (in == null) {
            throw new IllegalStateException("column-mappings.csv not found");
        }

        Map<String, List<ColumnMapping>> groups = new LinkedHashMap<>();

        try (BufferedReader br = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {

            String line;
            int lineNumber = 0;

            while ((line = br.readLine()) != null) {
                lineNumber++;
                line = line.trim();

                if (line.isEmpty() || line.startsWith("#")) {
                    continue;
                }

                String[] f = line.split(",", -1);

                // Accept legacy 9-column files; the new 10th column is optional encoding.
                if (f.length != LEGACY_FIELD_COUNT && f.length != FIELD_COUNT) {
                    throw new IllegalArgumentException(
                            "Invalid CSV line " + lineNumber
                                    + ": expected 9 (legacy) or 10 fields, got " + f.length
                    );
                }

                String encoding = f.length == FIELD_COUNT ? clean(f[9]) : "";
                ColumnMapping m = new ColumnMapping(
                        clean(f[0]),
                        clean(f[1]),
                        clean(f[2]),
                        clean(f[3]),
                        clean(f[4]),
                        clean(f[5]),
                        clean(f[6]),
                        clean(f[7]),
                        clean(f[8]),
                        encoding
                );

                validateMapping(m, lineNumber);

                groups.computeIfAbsent(m.sourceKey(), k -> new ArrayList<>())
                        .add(m);
            }
        }

        List<TableConfig> result = new ArrayList<>();

        for (List<ColumnMapping> mappings : groups.values()) {
            ColumnMapping first = mappings.get(0);

            for (ColumnMapping m : mappings) {
                if (!m.targetSchema().equalsIgnoreCase(first.targetSchema())
                        || !m.targetTable().equalsIgnoreCase(first.targetTable())) {
                    throw new IllegalArgumentException(
                            "A source table must map to one target table: "
                                    + first.sourceKey()
                    );
                }
            }

            result.add(new TableConfig(
                    first.sourceCatalog(),
                    first.sourceSchema(),
                    first.sourceTable(),
                    first.targetSchema(),
                    first.targetTable(),
                    new ArrayList<ColumnMapping>(mappings)
            ));
        }

        if (result.isEmpty()) {
            throw new IllegalArgumentException(
                    "column-mappings.csv contains no migration mappings"
            );
        }

        return result;
    }

    private static void validateMapping(ColumnMapping m, int line) {
        if (m.sourceCatalog().trim().isEmpty()
                || m.sourceSchema().trim().isEmpty()
                || m.sourceTable().trim().isEmpty()
                || m.sourceColumn().trim().isEmpty()
                || m.sourceType().trim().isEmpty()
                || m.targetSchema().trim().isEmpty()
                || m.targetTable().trim().isEmpty()
                || m.targetColumn().trim().isEmpty()
                || m.targetType().trim().isEmpty()) {

            throw new IllegalArgumentException(
                    "Empty field at CSV line " + line
            );
        }

        validateIdentifier(m.sourceSchema(), "sourceSchema", line);
        validateIdentifier(m.sourceTable(), "sourceTable", line);
        validateIdentifier(m.sourceColumn(), "sourceColumn", line);
        validateIdentifier(m.targetSchema(), "targetSchema", line);
        validateIdentifier(m.targetTable(), "targetTable", line);
        validateIdentifier(m.targetColumn(), "targetColumn", line);

        if (m.hasEncoding()) {
            String sourceType = TypeMapper.normalize(m.sourceType());
            if (!(sourceType.equals("char") || sourceType.equals("varchar"))) {
                throw new IllegalArgumentException("Encoding can only be set on text columns at CSV line " + line
                        + ": " + m.sourceColumn() + " has source type " + m.sourceType());
            }
            if (!Charset.isSupported(m.encoding())) {
                throw new IllegalArgumentException("Unsupported Java charset at CSV line " + line
                        + ": " + m.encoding());
            }
        }
    }

    private static void validateIdentifier(
            String value,
            String field,
            int line) {

        if (!value.matches("[A-Za-z_][A-Za-z0-9_$#]*")) {
            throw new IllegalArgumentException(
                    "Invalid SQL identifier in " + field
                            + " at CSV line " + line + ": " + value
            );
        }
    }

    private static String clean(String s) {
        String v = s.trim();

        if (v.startsWith("\"") && v.endsWith("\"") && v.length() >= 2) {
            v = v.substring(1, v.length() - 1);
        }

        return v;
    }
}
