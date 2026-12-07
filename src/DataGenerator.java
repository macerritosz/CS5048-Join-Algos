import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.stream.Stream;

/**
 * Generates datasets of fixed 40-byte records:
 *
 *   B01-Rec001,Name001,address001,0307...
 *
 * The comma-separated fields are padded to exactly 40 bytes. RandomV is in 1..5000
 * by default, and "..." marks the end of the record.
 *
 * Output: Dataset/GeneratedDataset-X/X{fileId}.txt  (dataset X = A, B, C, ...)
 * Every dataset gets the same number of files and records per file.
 */
public class DataGenerator {

    public static final String DATASETS_ROOT = "Dataset";
    public static final String FOLDER_PREFIX = "GeneratedDataset-";
    public static final int RECORD_SIZE = 40;
    public static final int MAX_RANDOM_V = 5000;
    public static final int MAX_DATASETS = 26;   // letters A-Z
    public static final int MAX_FILES = 1000;
    public static final int MAX_RECORDS = 999;   // record number is 3 digits

    private final Random random = new Random();

    /**
     * Creates datasetCount datasets, each with filesPerDataset files of recordsPerFile records
     * and RandomV values from 1 through MAX_RANDOM_V.
     * Previously generated dataset folders are cleared before writing the new datasets.
     */
    public void generate(int datasetCount, int filesPerDataset, int recordsPerFile) throws IOException {
        generate(datasetCount, filesPerDataset, recordsPerFile, MAX_RANDOM_V);
    }

    /**
     * Creates datasets using RandomV values from 1 through maxRandomV.
     * Previously generated dataset folders are cleared before writing the new datasets.
     */
    public void generate(int datasetCount, int filesPerDataset, int recordsPerFile, int maxRandomV)
            throws IOException {
        if (datasetCount < 1 || datasetCount > MAX_DATASETS)
            throw new IllegalArgumentException("Datasets must be 1-" + MAX_DATASETS);
        if (filesPerDataset < 1 || filesPerDataset > MAX_FILES)
            throw new IllegalArgumentException("Files per dataset must be 1-" + MAX_FILES);
        if (recordsPerFile < 1 || recordsPerFile > MAX_RECORDS)
            throw new IllegalArgumentException("Records per file must be 1-" + MAX_RECORDS);
        if (maxRandomV < 1 || maxRandomV > MAX_RANDOM_V)
            throw new IllegalArgumentException("Maximum RandomV must be 1-" + MAX_RANDOM_V);

        clearGeneratedDatasets();

        for (int d = 0; d < datasetCount; d++) {
            String name = String.valueOf((char) ('A' + d));
            Path folder = Paths.get(DATASETS_ROOT, FOLDER_PREFIX + name);
            Files.createDirectories(folder);

            for (int fileId = 1; fileId <= filesPerDataset; fileId++) {
                Path file = folder.resolve(name + fileId + ".txt");
                try (BufferedWriter writer = Files.newBufferedWriter(file, StandardCharsets.US_ASCII)) {
                    for (int rec = 1; rec <= recordsPerFile; rec++) {
                        writer.write(buildRecord(name, fileId, rec, maxRandomV));
                    }
                }
            }
            System.out.println("Dataset " + name + ": " + filesPerDataset + " files x "
                    + recordsPerFile + " records -> " + folder);
        }
    }

    /** Removes generated dataset folders directly under the configured dataset root. */
    private void clearGeneratedDatasets() throws IOException {
        Path root = Paths.get(DATASETS_ROOT);
        if (!Files.isDirectory(root)) {
            return;
        }

        try (Stream<Path> children = Files.list(root)) {
            Path[] generatedFolders = children
                    .filter(Files::isDirectory)
                    .filter(path -> path.getFileName().toString().startsWith(FOLDER_PREFIX))
                    .toArray(Path[]::new);

            for (Path folder : generatedFolders) {
                Files.walkFileTree(folder, new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                            throws IOException {
                        Files.delete(file);
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult postVisitDirectory(Path directory, IOException error)
                            throws IOException {
                        if (error != null) {
                            throw error;
                        }
                        Files.delete(directory);
                        return FileVisitResult.CONTINUE;
                    }
                });
            }
        }
    }

    /** Builds one record of exactly RECORD_SIZE ASCII characters (= bytes). */
    String buildRecord(String dataset, int fileId, int rec) {
        return buildRecord(dataset, fileId, rec, MAX_RANDOM_V);
    }

    private String buildRecord(String dataset, int fileId, int rec, int maxRandomV) {
        int randomV = random.nextInt(maxRandomV) + 1;
        String record = String.format("%s%02d-Rec%03d,Name%03d,address%03d,%04d...",
                dataset, fileId, rec, rec, rec, randomV);
        if (record.length() <= RECORD_SIZE) {
            record = String.format("%-" + RECORD_SIZE + "s", record);
        }
        if (record.length() != RECORD_SIZE)
            throw new IllegalStateException("Record is " + record.length() + " bytes: " + record);
        return record;
    }

    /** Names (A, B, ...) of the datasets found under the Dataset folder, sorted. */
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

    /** Path prefix for a dataset: "A" -> Dataset/GeneratedDataset-A/A (file i = prefix + i + ".txt"). */
    public static String pathPrefix(String datasetName) {
        return DATASETS_ROOT + "/" + FOLDER_PREFIX + datasetName + "/" + datasetName;
    }
}
