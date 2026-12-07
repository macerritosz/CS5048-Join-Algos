import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

/**
 * External sort-merge join for A.RandomV = B.RandomV.
 *
 * Records are sorted in bounded-size in-memory chunks, merged into sorted
 * temporary files, then joined by scanning the two sorted files once.
 */
public class SortMergeJoin {

    // A chunk becomes one already-sorted run; fan-in limits open files per merge.
    private static final int DEFAULT_MEMORY_RECORDS = 100_000;
    private static final int DEFAULT_MERGE_FAN_IN = 32;
    private static final String DEFAULT_OUTPUT_PATH = "SortMergeJoinOutput.txt";

    private final DatabaseManager db;
    private final int memoryRecords;
    private final int mergeFanIn;
    private final Path outputPath;

    public long lastComparisons;
    public long lastMatches;

    /** Uses defaults suitable for the project: 100,000 records and 32-way merging. */
    public SortMergeJoin(DatabaseManager db) {
        this(db, DEFAULT_MEMORY_RECORDS, DEFAULT_MERGE_FAN_IN, DEFAULT_OUTPUT_PATH);
    }

    /**
     * @param memoryRecords maximum records held while creating each sorted run
     * @param mergeFanIn maximum number of runs opened during a merge pass
     * @param outputPath path for the projected join results
     */
    public SortMergeJoin(DatabaseManager db, int memoryRecords, int mergeFanIn, String outputPath) {
        if (db == null) {
            throw new IllegalArgumentException("DatabaseManager must not be null.");
        }
        if (memoryRecords < 1) {
            throw new IllegalArgumentException("memoryRecords must be at least 1.");
        }
        if (mergeFanIn < 2) {
            throw new IllegalArgumentException("mergeFanIn must be at least 2.");
        }
        if (outputPath == null || outputPath.trim().isEmpty()) {
            throw new IllegalArgumentException("outputPath must not be empty.");
        }

        this.db = db;
        this.memoryRecords = memoryRecords;
        this.mergeFanIn = mergeFanIn;
        this.outputPath = Paths.get(outputPath);
    }

    /**
     * Executes the equality join and writes A.Col1, A.Col2, B.Col1, B.Col2
     * to the configured output file.
     */
    public void executeSortMergeJoin() {
        long startTime = System.currentTimeMillis();
        lastComparisons = 0;
        lastMatches = 0;

        Path tempDirectory = null;
        try {
            // External sort creates small sorted runs first, then merges each side
            // down to one complete sorted file before the join begins.
            tempDirectory = Files.createTempDirectory("sort-merge-join-");
            List<Path> sortedA = externallySort(db.datasetAPath, "a", tempDirectory);
            List<Path> sortedB = externallySort(db.datasetBPath, "b", tempDirectory);
            Path mergedA = mergeAllRuns(sortedA, "a", tempDirectory);
            Path mergedB = mergeAllRuns(sortedB, "b", tempDirectory);
            joinSortedFiles(mergedA, mergedB);
        } catch (IOException e) {
            throw new RuntimeException("Sort-merge join failed.", e);
        } finally {
            // Runs are only intermediate data; retain the final join output, not these files.
            if (tempDirectory != null) {
                deleteTemporaryFiles(tempDirectory);
            }
        }

        db.lastComparisons = lastComparisons;
        long elapsed = System.currentTimeMillis() - startTime;
        System.out.println("\nSort-Merge Join Results:");
        System.out.println("Matches: " + lastMatches + " (written to " + outputPath + ")");
        System.out.println("Comparisons (join-key comparisons): " + lastComparisons);
        System.out.println("Execution Time: " + elapsed + " ms");
    }

    private List<Path> externallySort(String pathPrefix, String label, Path tempDirectory)
            throws IOException {
        List<Path> runs = new ArrayList<>();
        // Only this chunk is held in memory. When full, it is sorted and saved as a run.
        List<String> chunk = new ArrayList<>(memoryRecords);

        for (int fileId = 1; fileId <= db.totalFiles; fileId++) {
            Path file = Paths.get(pathPrefix + fileId + ".txt");
            try (InputStream input = Files.newInputStream(file)) {
                String record;
                while ((record = readRecord(input, file.toString())) != null) {
                    chunk.add(record);
                    if (chunk.size() == memoryRecords) {
                        runs.add(writeSortedRun(chunk, label, tempDirectory));
                        chunk.clear();
                    }
                }
            }
        }

        if (!chunk.isEmpty()) {
            runs.add(writeSortedRun(chunk, label, tempDirectory));
        }
        if (runs.isEmpty()) {
            throw new IOException("Dataset contains no records: " + pathPrefix);
        }
        return runs;
    }

    private Path writeSortedRun(List<String> records, String label, Path tempDirectory)
            throws IOException {
        // Sort by the join key, then persist fixed-width records so they can be streamed later.
        Collections.sort(records, new Comparator<String>() {
            @Override
            public int compare(String first, String second) {
                return Integer.compare(db.extractRandomV(first), db.extractRandomV(second));
            }
        });

        Path run = Files.createTempFile(tempDirectory, label + "-run-", ".dat");
        try (OutputStream output = Files.newOutputStream(run)) {
            for (String record : records) {
                writeRecord(output, record);
            }
        }
        return run;
    }

    private Path mergeAllRuns(List<Path> runs, String label, Path tempDirectory)
            throws IOException {
        List<Path> currentRuns = new ArrayList<>(runs);

        // Each pass merges groups of at most mergeFanIn runs. Repeating passes
        // supports datasets that create more runs than can be merged at once.
        while (currentRuns.size() > 1) {
            List<Path> nextPass = new ArrayList<>();
            for (int start = 0; start < currentRuns.size(); start += mergeFanIn) {
                int end = Math.min(start + mergeFanIn, currentRuns.size());
                List<Path> batch = currentRuns.subList(start, end);

                if (batch.size() == 1) {
                    nextPass.add(batch.get(0));
                } else {
                    Path mergedRun = Files.createTempFile(tempDirectory, label + "-merge-", ".dat");
                    mergeRuns(batch, mergedRun);
                    nextPass.add(mergedRun);
                    for (Path oldRun : batch) {
                        Files.delete(oldRun);
                    }
                }
            }
            currentRuns = nextPass;
        }
        return currentRuns.get(0);
    }

    private void mergeRuns(List<Path> runs, Path outputPath) throws IOException {
        List<RunCursor> cursors = new ArrayList<>();
        // The queue always contains the smallest unread record from each run.
        // Removing its minimum and advancing that run produces globally sorted output.
        PriorityQueue<RunCursor> queue = new PriorityQueue<>(new Comparator<RunCursor>() {
            @Override
            public int compare(RunCursor first, RunCursor second) {
                int byKey = Integer.compare(first.key, second.key);
                return byKey != 0 ? byKey : Integer.compare(first.order, second.order);
            }
        });

        try (OutputStream output = Files.newOutputStream(outputPath)) {
            for (int i = 0; i < runs.size(); i++) {
                RunCursor cursor = new RunCursor(runs.get(i), i);
                cursors.add(cursor);
                if (cursor.record != null) {
                    queue.add(cursor);
                }
            }

            while (!queue.isEmpty()) {
                RunCursor cursor = queue.remove();
                writeRecord(output, cursor.record);
                cursor.advance();
                if (cursor.record != null) {
                    queue.add(cursor);
                }
            }
        } finally {
            for (RunCursor cursor : cursors) {
                cursor.close();
            }
        }
    }

    private void joinSortedFiles(Path sortedA, Path sortedB) throws IOException {
        try (InputStream inputA = Files.newInputStream(sortedA);
             InputStream inputB = Files.newInputStream(sortedB);
             BufferedWriter writer = Files.newBufferedWriter(outputPath, StandardCharsets.US_ASCII)) {

            String aRecord = readRecord(inputA, sortedA.toString());
            String bRecord = readRecord(inputB, sortedB.toString());

            while (aRecord != null && bRecord != null) {
                int aKey = db.extractRandomV(aRecord);
                int bKey = db.extractRandomV(bRecord);
                lastComparisons++;

                // Since both inputs are sorted, a smaller key cannot match the
                // current or any later key on the other side, so advance it.
                if (aKey < bKey) {
                    aRecord = readRecord(inputA, sortedA.toString());
                } else if (aKey > bKey) {
                    bRecord = readRecord(inputB, sortedB.toString());
                } else {
                    // A key can occur multiple times on either side. Read each
                    // complete group and emit its Cartesian product to preserve all matches.
                    KeyGroup aGroup = readKeyGroup(inputA, aRecord, aKey, sortedA.toString());
                    KeyGroup bGroup = readKeyGroup(inputB, bRecord, bKey, sortedB.toString());
                    for (String a : aGroup.records) {
                        for (String b : bGroup.records) {
                            writer.write(projectColumns(a, b));
                            writer.newLine();
                            lastMatches++;
                        }
                    }
                    aRecord = aGroup.nextRecord;
                    bRecord = bGroup.nextRecord;
                }
            }
        }
    }

    private KeyGroup readKeyGroup(InputStream input, String firstRecord, int key, String source)
            throws IOException {
        List<String> group = new ArrayList<>();
        String record = firstRecord;
        // Consume consecutive equal-key records and retain the first record of the next key.
        while (record != null && db.extractRandomV(record) == key) {
            group.add(record);
            record = readRecord(input, source);
        }
        return new KeyGroup(group, record);
    }

    private static class KeyGroup {
        private final List<String> records;
        private final String nextRecord;

        private KeyGroup(List<String> records, String nextRecord) {
            this.records = records;
            this.nextRecord = nextRecord;
        }
    }

    private String projectColumns(String aRecord, String bRecord) {
        String[] a = aRecord.split(",");
        String[] b = bRecord.split(",");
        if (a.length < 2 || b.length < 2) {
            throw new IllegalArgumentException("Record does not contain the expected columns.");
        }
        return a[0].trim() + ", " + a[1].trim() + ", "
                + b[0].trim() + ", " + b[1].trim();
    }

    private static String readRecord(InputStream input, String source) throws IOException {
        byte[] bytes = new byte[DatabaseManager.RECORD_SIZE];
        int offset = 0;
        // InputStream reads may return fewer bytes than requested; fill a complete record.
        while (offset < bytes.length) {
            int count = input.read(bytes, offset, bytes.length - offset);
            if (count == -1) {
                if (offset == 0) {
                    return null;
                }
                throw new IOException("Incomplete fixed-width record in " + source);
            }
            offset += count;
        }
        return new String(bytes, StandardCharsets.US_ASCII);
    }

    private static void writeRecord(OutputStream output, String record) throws IOException {
        byte[] bytes = record.getBytes(StandardCharsets.US_ASCII);
        if (bytes.length != DatabaseManager.RECORD_SIZE) {
            throw new IOException("Expected a " + DatabaseManager.RECORD_SIZE
                    + "-byte record, found " + bytes.length + " bytes.");
        }
        output.write(bytes);
    }

    private void deleteTemporaryFiles(Path tempDirectory) {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(tempDirectory)) {
            for (Path file : files) {
                Files.deleteIfExists(file);
            }
            Files.deleteIfExists(tempDirectory);
        } catch (IOException e) {
            throw new RuntimeException("Could not remove sort-merge temporary files.", e);
        }
    }

    private class RunCursor {
        private final InputStream input;
        private final int order;
        private String record;
        private int key;

        private RunCursor(Path path, int order) throws IOException {
            this.input = Files.newInputStream(path);
            this.order = order;
            advance();
        }

        // A cursor exposes one current record/key from a run to the merge priority queue.
        private void advance() throws IOException {
            record = readRecord(input, "temporary run");
            if (record != null) {
                key = db.extractRandomV(record);
            }
        }

        private void close() throws IOException {
            input.close();
        }
    }
}
