import java.io.BufferedWriter;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class IndexManager extends DatabaseManager {

    // Valid RandomV keys are 1..5000, so the array has 5001 slots and RandomV is the slot.
    private static final int MAX_KEY = 5000;
    private static final String INDEX_JOIN_OUTPUT = "IndexJoinOutput.txt";

    // Several records can share a RandomV, so each key maps to a list of records.
    public HashMap<Integer, List<String>> hashIndex;
    public List<String>[] arrayIndex;

    // Path prefix of the dataset this index was built on (e.g. Dataset/GeneratedDataset-A/A)
    public String indexedPrefix;
    private int indexedRecordCount;

    public IndexManager(DatabaseManager db) {
        super(db);
    }

    /**
     * Creates the hash and array indexes on RandomV in one pass.
     *
     * @param datasetPathPrefix path prefix, e.g. DataGenerator.pathPrefix("A")
     *                          (Dataset/GeneratedDataset-A/A); file i is prefix + i + ".txt"
     */
    @SuppressWarnings("unchecked")
    public void createIndex(String datasetPathPrefix) {
        hashIndex = new HashMap<>();
        arrayIndex = new List[MAX_KEY + 1];
        indexedPrefix = datasetPathPrefix;
        indexedRecordCount = 0;

        int[] layout = detectLayout(datasetPathPrefix);
        totalFiles = layout[0];
        recordsPerFile = layout[1];

        for (int fileId = 1; fileId <= totalFiles; fileId++) {
            for (String record : readRecords(datasetPathPrefix + fileId + ".txt", recordsPerFile)) {
                int randomV = extractRandomV(record);
                addToHash(randomV, record);
                addToArray(randomV, record);
                indexedRecordCount++;
            }
        }
    }

    /** True if this index was built on dataset A or B of the selected pair. */
    public boolean coversSelection(DatabaseManager db) {
        return indexedPrefix != null
                && (indexedPrefix.equals(db.datasetAPath) || indexedPrefix.equals(db.datasetBPath));
    }

    /**
     * Index nested-loop join for:
     *
     * SELECT A.Col1, A.Col2, B.Col1, B.Col2 FROM A, B WHERE A.RandomV = B.RandomV
     *
     * Scans the non-indexed dataset one file at a time and probes the hash index
     * for each record's RandomV. Results go to IndexJoinOutput.txt.
     */
    public void executeIndexEqualityJoin(DatabaseManager db) {
        long startTime = System.currentTimeMillis();

        boolean indexOnA = indexedPrefix.equals(db.datasetAPath);
        String outerPrefix = indexOnA ? db.datasetBPath : db.datasetAPath;
        long matches = 0;
        long lookups = 0;

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(INDEX_JOIN_OUTPUT))) {
            for (int fileId = 1; fileId <= db.totalFiles; fileId++) {
                for (String outer : readRecords(outerPrefix + fileId + ".txt", db.recordsPerFile)) {

                    // One hash-index lookup replaces scanning the other dataset
                    lookups++;
                    
                    List<String> inner = hashIndex.get(extractRandomV(outer));
                    if (inner == null) continue;

                    for (String indexed : inner) {
                        String aRecord = indexOnA ? indexed : outer;
                        String bRecord = indexOnA ? outer : indexed;
                        writer.write(projectColumns(aRecord, bRecord));
                        writer.newLine();
                        matches++;
                    }
                }
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }

        long endTime = System.currentTimeMillis();
        System.out.println("\nIndex Nested Loop Join Results (hash index on "
                + (indexOnA ? "A" : "B") + "):");
        lastComparisons = lookups;
        db.lastComparisons = lookups;

        System.out.println("Matches: " + matches + " (written to " + INDEX_JOIN_OUTPUT + ")");
        System.out.println("Comparisons (hash index lookups, 1 per outer record): " + lookups);
        System.out.println("Execution Time: " + (endTime - startTime) + " ms");
    }

    /**
     * Index nested-loop join for:
     *
     * SELECT count(*) FROM A, B WHERE A.RandomV > B.RandomV
     *
     * Uses the array index, which is ordered by RandomV. One pass over its slots
     * builds atMost[k] = number of indexed records with RandomV <= k. Each record
     * of the non-indexed dataset then gets its match count from a single lookup:
     *   index on A: A.RandomV > b  ->  total - atMost[b]
     *   index on B: B.RandomV < a  ->  atMost[a - 1]
     */
    public void executeIndexGreaterThanCount(DatabaseManager db) {
        long startTime = System.currentTimeMillis();

        boolean indexOnA = indexedPrefix.equals(db.datasetAPath);
        String outerPrefix = indexOnA ? db.datasetBPath : db.datasetAPath;

        long[] atMost = new long[MAX_KEY + 1];
        long running = 0;
        for (int key = 0; key <= MAX_KEY; key++) {
            
            if (arrayIndex[key] != null) running += arrayIndex[key].size();
            atMost[key] = running;
        }

        long slotsScanned = MAX_KEY + 1;
        long lookups = 0;

        long count = 0;
        for (int fileId = 1; fileId <= db.totalFiles; fileId++) {
            for (String outer : readRecords(outerPrefix + fileId + ".txt", db.recordsPerFile)) {
                
                lookups++;
                
                int v = extractRandomV(outer);
                if (indexOnA) {
                    count += indexedRecordCount - atMost[v];
                } else if (v > 0) {
                    count += atMost[v - 1];
                }
            }
        }

        long endTime = System.currentTimeMillis();
        System.out.println("\nIndex Nested Loop Join Results (array index on "
                + (indexOnA ? "A" : "B") + "):");
        lastComparisons = slotsScanned + lookups;
        db.lastComparisons = lastComparisons;

        System.out.println("Count: " + count);
        System.out.println("Comparisons (" + slotsScanned + " index slots scanned + "
                + lookups + " lookups): " + lastComparisons);
        System.out.println("Execution Time: " + (endTime - startTime) + " ms");
    }

    /** Reads one file as a list of trimmed 40-byte records. */
    private List<String> readRecords(String filePath, int expectedRecords) {
        List<String> records = new ArrayList<>(expectedRecords);
        try (FileInputStream in = new FileInputStream(filePath)) {
            byte[] recordBytes = new byte[RECORD_SIZE];
            int bytesRead;
            
            while ((bytesRead = in.read(recordBytes, 0, RECORD_SIZE)) != -1) {
                if (bytesRead != RECORD_SIZE)
                    throw new IOException("Could not read full " + RECORD_SIZE + "-byte record in " + filePath);
                records.add(new String(recordBytes, StandardCharsets.UTF_8).trim());
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if (records.size() != expectedRecords) {
            System.out.println("Warning: " + filePath + " has " + records.size()
                    + " records, expected " + expectedRecords + ".");
        }
        return records;
    }

    /** A.Col1, A.Col2, B.Col1, B.Col2 */
    private static String projectColumns(String aRecord, String bRecord) {
        String[] a = aRecord.split(",");
        String[] b = bRecord.split(",");
        return a[0].trim() + ", " + a[1].trim() + ", " + b[0].trim() + ", " + b[1].trim();
    }

    private void addToHash(int randomV, String record) {
        hashIndex.computeIfAbsent(randomV, k -> new ArrayList<>()).add(record);
    }

    private void addToArray(int randomV, String record) {
        if (randomV < 0 || randomV > MAX_KEY) {
            throw new IllegalArgumentException("RandomV out of range: " + randomV);
        }
        if (arrayIndex[randomV] == null) {
            arrayIndex[randomV] = new ArrayList<>();
        }
        arrayIndex[randomV].add(record);
    }
}
