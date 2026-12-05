import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/**
 * Generates datasets of fixed 40-byte records:
 *
 *   B01-Rec001, Name001, address001, 0307...
 *
 * Layout: {dataset}{file:02d}-Rec{rec:03d}, Name{rec:03d}, address{rec:03d}, {RandomV:04d}...
 * RandomV is random in 1..5000 and "..." is the record separator.
 *
 * Output: Datasets/GeneratedDataset-X/X{fileId}.txt  (dataset X = A, B, C, ...)
 * Every dataset gets the same number of files and records per file.
 */
public class DataGenerator {

    public static final String DATASETS_ROOT = "Datasets";
    public static final String FOLDER_PREFIX = "GeneratedDataset-";
    public static final int RECORD_SIZE = 40;
    public static final int MAX_RANDOM_V = 5000;
    public static final int MAX_DATASETS = 26;   // letters A-Z
    public static final int MAX_FILES = 99;      // file number is 2 digits
    public static final int MAX_RECORDS = 999;   // record number is 3 digits

    private final Random random = new Random();

    /**
     * Creates datasetCount datasets, each with filesPerDataset files of recordsPerFile records.
     * Existing files with the same names are overwritten.
     */
    public void generate(int datasetCount, int filesPerDataset, int recordsPerFile) throws IOException {
        if (datasetCount < 1 || datasetCount > MAX_DATASETS)
            throw new IllegalArgumentException("Datasets must be 1-" + MAX_DATASETS);
        if (filesPerDataset < 1 || filesPerDataset > MAX_FILES)
            throw new IllegalArgumentException("Files per dataset must be 1-" + MAX_FILES);
        if (recordsPerFile < 1 || recordsPerFile > MAX_RECORDS)
            throw new IllegalArgumentException("Records per file must be 1-" + MAX_RECORDS);

        for (int d = 0; d < datasetCount; d++) {
            String name = String.valueOf((char) ('A' + d));
            Path folder = Paths.get(DATASETS_ROOT, FOLDER_PREFIX + name);
            Files.createDirectories(folder);

            for (int fileId = 1; fileId <= filesPerDataset; fileId++) {
                Path file = folder.resolve(name + fileId + ".txt");
                try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.US_ASCII)) {
                    for (int rec = 1; rec <= recordsPerFile; rec++) {
                        writer.write(buildRecord(name, fileId, rec));
                    }
                }
            }
            System.out.println("Dataset " + name + ": " + filesPerDataset + " files x "
                    + recordsPerFile + " records -> " + folder);
        }
    }

    /** Builds one record of exactly RECORD_SIZE ASCII characters (= bytes). */
    String buildRecord(String dataset, int fileId, int rec) {
        int randomV = random.nextInt(MAX_RANDOM_V) + 1;
        String record = String.format("%s%02d-Rec%03d, Name%03d, address%03d, %04d...",
                dataset, fileId, rec, rec, rec, randomV);
        if (record.length() != RECORD_SIZE)
            throw new IllegalStateException("Record is " + record.length() + " bytes: " + record);
        return record;
    }

    /** Names (A, B, ...) of the datasets found under the Datasets folder, sorted. */
    public static List<String> listDatasets() {
        List<String> names = new ArrayList<>();
        Path root = Paths.get(DATASETS_ROOT);
        if (!Files.isDirectory(root)) {
            return names;
        }
        try (Stream<Path> children = Files.list(root)) {
            children.filter(Files::isDirectory)
                    .map(p -> p.getFileName().toString())
                    .filter(n -> n.startsWith(FOLDER_PREFIX) && n.length() > FOLDER_PREFIX.length())
                    .map(n -> n.substring(FOLDER_PREFIX.length()))
                    .sorted()
                    .forEach(names::add);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        return names;
    }

    /** Path prefix for a dataset: "A" -> Datasets/GeneratedDataset-A/A (file i = prefix + i + ".txt"). */
    public static String pathPrefix(String datasetName) {
        return DATASETS_ROOT + "/" + FOLDER_PREFIX + datasetName + "/" + datasetName;
    }
}
