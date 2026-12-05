import java.io.BufferedWriter;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

public class DatabaseManager {

   //Dataset information
    // Dataset layout; set by configureDatasets/detectLayout (defaults match the original spec)
    public int totalFiles = 99;
    public static final int RECORD_SIZE = 40;
    public int recordsPerFile = 100;
    public final int TOTAL_BUCKETS = 50;
    
    // Dataset-A&B paths and output
    public String datasetAPath = "Dataset/GeneratedDataset-A/A";
    public String datasetBPath = "Dataset/GeneratedDataset-B/B";
    private static final String HASH_JOIN_OUTPUT = "HashJoinOutput.txt";

    // Number of RandomV comparisons made by the most recent join (for performance tests)
    public long lastComparisons = 0;

    //HashTable as list of strings
    // 50 buckets
    private List<String>[] hashTable;

    public DatabaseManager() {
        hashTable = new ArrayList[TOTAL_BUCKETS];

        for (int i = 0; i < TOTAL_BUCKETS; i++) {
            hashTable[i] = new ArrayList<>();
        }
    }

    public DatabaseManager(DatabaseManager other) {

        this.hashTable = other.hashTable;
        this.totalFiles = other.totalFiles;
        this.recordsPerFile = other.recordsPerFile;
        this.datasetAPath = other.datasetAPath;
        this.datasetBPath = other.datasetBPath;
    }

    /**
     * Counts the files (prefix1.txt, prefix2.txt, ...) of a dataset and the records in each.
     *
     * @return {totalFiles, recordsPerFile}, or {0, 0} if the dataset has no files
     */
    public static int[] detectLayout(String pathPrefix) {
        int files = 0;
        while (Files.exists(Paths.get(pathPrefix + (files + 1) + ".txt"))) {
            files++;
        }
        if (files == 0) {
            return new int[] {0, 0};
        }
        try {
            long size = Files.size(Paths.get(pathPrefix + "1.txt"));
            return new int[] {files, (int) (size / RECORD_SIZE)};
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**
     * Selects the two datasets to join and adopts their layout.
     * Both must have the same number of files and records per file.
     */
    public void configureDatasets(String pathPrefixA, String pathPrefixB) {
        int[] a = detectLayout(pathPrefixA);
        int[] b = detectLayout(pathPrefixB);
        if (a[0] == 0 || b[0] == 0) {
            throw new IllegalArgumentException("A selected dataset has no files.");
        }
        if (a[0] != b[0] || a[1] != b[1]) {
            throw new IllegalArgumentException("Datasets differ in layout: "
                    + a[0] + " files x " + a[1] + " records vs "
                    + b[0] + " files x " + b[1] + " records.");
        }
        this.datasetAPath = pathPrefixA;
        this.datasetBPath = pathPrefixB;
        this.totalFiles = a[0];
        this.recordsPerFile = a[1];
    }

    /**
     * Executes:
     *
     * SELECT A.Col1, A.Col2, B.Col1, B.Col2
     * FROM A, B
     * WHERE A.RandomV = B.RandomV
     */
    public void executeHashJoin() {

        long startTime = System.currentTimeMillis();
        lastComparisons = 0;

        // Step 1:
        // Build hash table on Dataset-A
        buildHashTableOnA();

        // Step 2:
        // Scan Dataset-B and probe hash table
        searchDatasetB();

        long endTime = System.currentTimeMillis();

        System.out.println("\nComparisons (A.RandomV = B.RandomV checks): " + lastComparisons);
        System.out.println("Execution Time: "
                + (endTime - startTime)
                + " ms");
    }

    /**
     * Builds hash table using GeneratedDataset-A
     */
    private void buildHashTableOnA() {
        // Start fresh so repeated runs or a new dataset selection don't keep stale records
        for (List<String> bucket : hashTable) {
            bucket.clear();
        }

        for (int fileId = 1; fileId <= totalFiles; fileId++) {

            String filePath = datasetAPath + fileId + ".txt";

            try (FileInputStream fileInput = new FileInputStream(filePath)) {
                int totalBytesRead = 0;

                while (totalBytesRead < RECORD_SIZE * recordsPerFile) {
                    byte[] recordBytes = new byte[RECORD_SIZE];

                    int bytesRead = fileInput.read(recordBytes, 0, RECORD_SIZE);

                    if (bytesRead == -1) {
                        break;
                    }

                    if (bytesRead != RECORD_SIZE) {
                        throw new IOException("Could not read full 40-byte record.");
                    }

                    totalBytesRead += bytesRead;

                    String record = new String(recordBytes, StandardCharsets.UTF_8).trim();

                    // Extract RandomV
                    int randomV = extractRandomV(record);

                    // Hash function
                    int bucketNumber = hashFunction(randomV);

                    // Store FULL record in bucket
                    hashTable[bucketNumber].add(record);
                }

            } catch (IOException e) {
                e.printStackTrace();
            }
        }
    }

    /**
     * Reads Dataset-B and probes matching bucket
     */
    private void searchDatasetB() {

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(HASH_JOIN_OUTPUT))) {

            for (int fileId = 1; fileId <= totalFiles; fileId++) {

                String filePath = datasetBPath + fileId + ".txt";

                try (FileInputStream fileInput = new FileInputStream(filePath)) {
                    int totalBytesRead = 0;
                    int outputLen = 0;

                    while (totalBytesRead < RECORD_SIZE * recordsPerFile) {

                        byte[] recordBytes = new byte[RECORD_SIZE];

                        int bytesRead = fileInput.read(recordBytes, 0, RECORD_SIZE);

                        if (bytesRead == -1) {
                            break;
                        }

                        if (bytesRead != RECORD_SIZE) {
                            throw new IOException("Could not read full 40-byte record.");
                        }

                        totalBytesRead += bytesRead;

                        String bRecord = new String(recordBytes, StandardCharsets.UTF_8).trim();

                        // Extract B.RandomV
                        int bRandomV = extractRandomV(bRecord);

                        int bucketNumber = hashFunction(bRandomV);

                        // Compare with all records in same bucket
                        for (String aRecord : hashTable[bucketNumber]) {

                            int aRandomV = extractRandomV(aRecord);

                            lastComparisons++;

                            // Join condition:
                            // A.RandomV = B.RandomV
                            if (aRandomV == bRandomV) {

                                // Produce output:
                                // A.Col1, A.Col2, B.Col1, B.Col2

                                String[] aParts = aRecord.split(",");
                                String[] bParts = bRecord.split(",");

                                String output =
                                        aParts[0].trim() + ", " +
                                                aParts[1].trim() + ", " +
                                                bParts[0].trim() + ", " +
                                                bParts[1].trim();

                                outputLen++;


                                // Write to external file
                                writer.write(output);
                                writer.newLine();

                            }
                        }
                    }
                    System.out.println("Found File Count:");
                    System.out.println(outputLen);
                } catch (IOException e) {
                    e.printStackTrace();
                }

            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    /**

     * Executes:
     *
     * SELECT count(*)
     * FROM A, B
     * WHERE A.RandomV > B.RandomV
     */
    public void executeNestedLoopJoin() {

        long startTime = System.currentTimeMillis();

        long count = 0;
        long comparisons = 0;

        // loop through A dataset
        for (int aFileId = 1; aFileId <= totalFiles; aFileId++) {

            // Memory can only hold ONE file at a time
            List<Integer> aFileRecords = loadFileIntoMemory(
                    datasetAPath + aFileId + ".txt"
            );

            //Scan all of B Data
            for (int bFileId = 1; bFileId <= totalFiles; bFileId++) {

                String bFilePath = datasetBPath + bFileId + ".txt";

                try (FileInputStream fileInput = new FileInputStream(bFilePath)) {

                    int totalBytesRead = 0;

                    while (totalBytesRead <
                            RECORD_SIZE * recordsPerFile) {

                        byte[] recordBytes = new byte[RECORD_SIZE];

                        int bytesRead = fileInput.read(recordBytes, 0, RECORD_SIZE);

                        if (bytesRead == -1) {
                            break;
                        }

                        if (bytesRead != RECORD_SIZE) {
                            throw new IOException("Could not read full record.");
                        }

                        totalBytesRead += bytesRead;

                        String bRecord = new String(recordBytes, StandardCharsets.UTF_8).trim();

                        int bRandomV = extractRandomV(bRecord);

                        // Compare with every record currently in memory
                        comparisons += aFileRecords.size();
                        for (Integer aRandomV : aFileRecords) {
                            if (aRandomV > bRandomV) {
                                count++;
                            }
                        }
                    }

                } catch (IOException e) {
                    e.printStackTrace();
                }
            }
        }

        long endTime = System.currentTimeMillis();

        System.out.println("\nNested Loop Join Results:");
        lastComparisons = comparisons;

        System.out.println("Count: " + count);
        System.out.println("Comparisons (A.RandomV > B.RandomV checks): " + comparisons);
        System.out.println("Execution Time: "
                + (endTime - startTime)
                + " ms");
    }

    /**
     * Loads ONE file from Dataset-A into memory
     * Stores only RandomV values
     */
    private List<Integer> loadFileIntoMemory(String filePath) {

        List<Integer> records = new ArrayList<>();

        try (FileInputStream fileInput = new FileInputStream(filePath)) {

            int totalBytesRead = 0;

            while (totalBytesRead < RECORD_SIZE * recordsPerFile) {
                byte[] recordBytes = new byte[RECORD_SIZE];

                int bytesRead = fileInput.read(recordBytes, 0, RECORD_SIZE);

                if (bytesRead == -1) {
                    break;
                }

                if (bytesRead != RECORD_SIZE) {
                    throw new IOException("Could not read full record.");
                }

                totalBytesRead += bytesRead;

                String record = new String(recordBytes, StandardCharsets.UTF_8).trim();

                int randomV = extractRandomV(record);

                records.add(randomV);
            }

        } catch (IOException e) {
            e.printStackTrace();
        }

        return records;
    }

    /**
     * Hash Function
     * Maps RandomV into one of 50 buckets
     */
    private int hashFunction(int randomV) {
        return randomV % TOTAL_BUCKETS;
    }

    /**
     * Extracts RandomV from record
     * Format:
     * Ai-Recj, Namej, addressj, RandomV...
     */
    protected int extractRandomV(String record) {

        String[] parts = record.split(",");

        // Last column contains RandomV... remove the ...
        String randomVString = parts[3].replace(".", "").trim();

        return Integer.parseInt(randomVString);
    }
}