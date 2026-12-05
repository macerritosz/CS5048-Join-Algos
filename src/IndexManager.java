import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;

public class IndexManager extends DatabaseManager {

    // Valid RandomV keys are 1..5000, so the array has 5001 slots and RandomV is the slot.
    private static final int MAX_KEY = 5000;

    // Several records can share a RandomV, so each key maps to a list of records.
    public HashMap<Integer, List<String>> hashIndex;
    public List<String>[] arrayIndex;

    public IndexManager(DatabaseManager db) {
        super(db);
    }

    /**
     * Creates the hash and array indexes on RandomV in one pass.
     *
     * @param datasetPathPrefix path prefix, DataGenerator.pathPrefix("A")
     *                          (Datasets/GeneratedDataset-A/A); file i is prefix + i + ".txt"
     */
    @SuppressWarnings("unchecked")
    public void createIndex(String datasetPathPrefix) {
        hashIndex = new HashMap<>();
        arrayIndex = new List[MAX_KEY + 1];

        int[] layout = detectLayout(datasetPathPrefix);
        totalFiles = layout[0];
        recordsPerFile = layout[1];
        final int bytesPerFile = RECORD_SIZE * recordsPerFile;

        for (int fileId = 1; fileId <= totalFiles; fileId++) {
            try (FileInputStream fileToRead = new FileInputStream(datasetPathPrefix + fileId + ".txt")) {
                int totalBytesRead = 0;

                while (totalBytesRead < bytesPerFile) {
                    byte[] recordBytes = new byte[RECORD_SIZE];
                    int bytesRead = fileToRead.read(recordBytes, 0, RECORD_SIZE);

                    if (bytesRead == -1) break; // EOF
                    if (bytesRead != RECORD_SIZE)
                        throw new IOException("Could not read full " + RECORD_SIZE + "-byte record.");

                    totalBytesRead += bytesRead;

                    String record = new String(recordBytes, StandardCharsets.UTF_8).trim();
                    int randomV = extractRandomV(record);

                    addToHash(randomV, record);
                    addToArray(randomV, record);
                }

                if (totalBytesRead != bytesPerFile) {
                    System.out.println("Error: File " + fileId + " is not " + bytesPerFile + " bytes.");
                    return;
                }
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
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
