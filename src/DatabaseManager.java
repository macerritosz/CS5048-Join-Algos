import java.io.BufferedWriter;
import java.io.FileInputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

public class DatabaseManager {

   //Dataset information
    private final int TOTAL_FILES = 99;
    private final int RECORD_SIZE = 40;
    private final int RECORDS_PER_FILE = 100;
    private final int TOTAL_BUCKETS = 50;

    // Dataset-A&B paths and output
    private static final String DATASET_A_PATH = "GeneratedDataset-A/A";
    private static final String DATASET_B_PATH = "GeneratedDataset-B/B";
    private static final String HASH_JOIN_OUTPUT = "HashJoinOutput.txt";

    //HashTable as list of strings
    // 50 buckets
    private List<String>[] hashTable;

    public DatabaseManager() {
        hashTable = new ArrayList[TOTAL_BUCKETS];

        for (int i = 0; i < TOTAL_BUCKETS; i++) {
            hashTable[i] = new ArrayList<>();
        }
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

        // Step 1:
        // Build hash table on Dataset-A
        buildHashTableOnA();

        // Step 2:
        // Scan Dataset-B and probe hash table
        searchDatasetB();

        long endTime = System.currentTimeMillis();

        System.out.println("\nExecution Time: "
                + (endTime - startTime)
                + " ms");
    }

    /**
     * Builds hash table using GeneratedDataset-A
     */
    private void buildHashTableOnA() {

        for (int fileId = 1; fileId <= TOTAL_FILES; fileId++) {

            String filePath = DATASET_A_PATH + fileId + ".txt";

            try (FileInputStream fileInput = new FileInputStream(filePath)) {
                int totalBytesRead = 0;

                while (totalBytesRead < RECORD_SIZE * RECORDS_PER_FILE) {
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

            for (int fileId = 1; fileId <= TOTAL_FILES; fileId++) {

                String filePath = DATASET_B_PATH + fileId + ".txt";

                try (FileInputStream fileInput = new FileInputStream(filePath)) {
                    int totalBytesRead = 0;
                    int outputLen = 0;

                    while (totalBytesRead < RECORD_SIZE * RECORDS_PER_FILE) {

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

                                System.out.println(output);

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

        // loop through A dataset
        for (int aFileId = 1; aFileId <= TOTAL_FILES; aFileId++) {

            // Memory can only hold ONE file at a time
            List<Integer> aFileRecords = loadFileIntoMemory(
                    DATASET_A_PATH + aFileId + ".txt"
            );

            //Scan all of B Data
            for (int bFileId = 1; bFileId <= TOTAL_FILES; bFileId++) {

                String bFilePath = DATASET_B_PATH + bFileId + ".txt";

                try (FileInputStream fileInput = new FileInputStream(bFilePath)) {

                    int totalBytesRead = 0;

                    while (totalBytesRead <
                            RECORD_SIZE * RECORDS_PER_FILE) {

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
        System.out.println("Count: " + count);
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

            while (totalBytesRead < RECORD_SIZE * RECORDS_PER_FILE) {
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
    private int extractRandomV(String record) {

        String[] parts = record.split(",");

        // Last column contains RandomV... remove the ...
        String randomVString = parts[3].replace(".", "").trim();

        return Integer.parseInt(randomVString);
    }
}