import java.io.IOException;
import java.util.List;
import java.util.Scanner;

public class Main {

    public static void main(String[] args) {

        Scanner scanner = new Scanner(System.in);
        DatabaseManager db = new DatabaseManager();
        IndexManager index = null;
        boolean datasetsSelected = false;

        while (true) {
            System.out.println();
            System.out.println("=== Main Menu ===");
            if (datasetsSelected) {
                System.out.println("Selected datasets: A = " + db.datasetAPath
                        + ", B = " + db.datasetBPath
                        + " (" + db.totalFiles + " files x " + db.recordsPerFile + " records)");
            } else {
                System.out.println("Selected datasets: none");
            }
            System.out.println("Index: " + (index == null ? "none" : index.indexedPrefix));
            System.out.println("1) Run database manager (SQL joins)");
            System.out.println("2) Generate data");
            System.out.println("3) Select two datasets to join");
            System.out.println("4) Build index on a dataset");
            System.out.println("5) Exit");

            int choice = readInt(scanner, "Choose an option", 1, 5);
            if (choice == -1) break; // input ended

            switch (choice) {
                case 1:
                    if (!datasetsSelected) {
                        System.out.println("Select two datasets first (option 3).");
                    } else {
                        runDatabaseManager(scanner, db, index);
                    }
                    break;
                case 2:
                    if (runDataGenerator(scanner) && index != null) {
                        // Generation may have overwritten the indexed files
                        index = null;
                        System.out.println("Existing index discarded; rebuild it with option 4.");
                    }
                    break;
                case 3:
                    datasetsSelected = selectDatasets(scanner, db) || datasetsSelected;
                    break;
                case 4:
                    IndexManager built = buildIndex(scanner, db);
                    if (built != null) index = built;
                    break;
                default:
                    System.out.println("Program terminated.");
                    scanner.close();
                    return;
            }
        }
        scanner.close();
    }

    /** Returns true if any files were written. */
    private static boolean runDataGenerator(Scanner scanner) {
        int datasets = readInt(scanner, "Number of datasets", 1, DataGenerator.MAX_DATASETS);
        if (datasets == -1) return false;
        int files = readInt(scanner, "Files per dataset", 1, DataGenerator.MAX_FILES);
        if (files == -1) return false;
        int records = readInt(scanner, "Records per file", 1, DataGenerator.MAX_RECORDS);
        if (records == -1) return false;
        int maxRandomV = readInt(scanner, "Maximum RandomV (values will be 1 through this number)",
                1, DataGenerator.MAX_RANDOM_V);
        if (maxRandomV == -1) return false;

        try {
            new DataGenerator().generate(datasets, files, records, maxRandomV);
            System.out.println("Data generation complete.");
        } catch (IOException e) {
            e.printStackTrace();
        }
        return true;
    }


    /** Lists dataset folders under Dataset/ and lets the user pick two. Returns true on success. */
    private static boolean selectDatasets(Scanner scanner, DatabaseManager db) {
        List<String> names = listDatasetsWithLayout();
        if (names.size() < 2) {
            System.out.println("Need at least two datasets in " + DataGenerator.DATASETS_ROOT
                    + "/. Generate data first (option 2).");
            return false;
        }

        int first = readInt(scanner, "First dataset (A in the query)", 1, names.size());
        if (first == -1) return false;
        int second;
        while (true) {
            second = readInt(scanner, "Second dataset (B in the query)", 1, names.size());
            if (second == -1) return false;
            if (second != first) break;
            System.out.println("Choose a different dataset than the first one.");
        }

        try {
            db.configureDatasets(DataGenerator.pathPrefix(names.get(first - 1)),
                    DataGenerator.pathPrefix(names.get(second - 1)));
            System.out.println("Selected " + names.get(first - 1) + " and " + names.get(second - 1) + ".");
            return true;
        } catch (IllegalArgumentException e) {
            System.out.println("Cannot use these datasets: " + e.getMessage());
            return false;
        }
    }

    /** Lets the user pick one dataset and builds its hash and array indexes. Returns null on failure. */
    private static IndexManager buildIndex(Scanner scanner, DatabaseManager db) {
        List<String> names = listDatasetsWithLayout();
        if (names.isEmpty()) {
            System.out.println("No datasets in " + DataGenerator.DATASETS_ROOT
                    + "/. Generate data first (option 2).");
            return null;
        }

        int pick = readInt(scanner, "Dataset to index", 1, names.size());
        if (pick == -1) return null;
        String name = names.get(pick - 1);

        IndexManager index = new IndexManager(db);
        long start = System.currentTimeMillis();
        try {
            index.createIndex(DataGenerator.pathPrefix(name));
        } catch (RuntimeException e) {
            System.out.println("Index build failed: " + e.getMessage());
            return null;
        }
        long elapsed = System.currentTimeMillis() - start;

        int records = 0;
        for (List<String> bucket : index.hashIndex.values()) records += bucket.size();
        System.out.println("Built index on dataset " + name + ": " + records + " records, "
                + index.hashIndex.size() + " distinct RandomV values, " + elapsed + " ms.");
        return index;
    }

    /** Prints the numbered dataset menu and returns the names in the same order. */
    private static List<String> listDatasetsWithLayout() {
        List<String> names = DataGenerator.listDatasets();
        for (int i = 0; i < names.size(); i++) {
            int[] layout = DatabaseManager.detectLayout(DataGenerator.pathPrefix(names.get(i)));
            System.out.println((i + 1) + ") " + DataGenerator.FOLDER_PREFIX + names.get(i)
                    + " (" + layout[0] + " files x " + layout[1] + " records)");
        }
        return names;
    }

    private static final String EQUALITY_QUERY =
            "SELECT A.Col1, A.Col2, B.Col1, B.Col2 FROM A, B WHERE A.RandomV = B.RandomV";
    private static final String SORT_MERGE_QUERY =
            "SELECT A.Col1, A.Col2, B.Col1, B.Col2 FROM A, B WHERE A.RandomV = B.RandomV USING SORT-MERGE JOIN";
    private static final String GREATER_THAN_QUERY =
            "SELECT count(*) FROM A, B WHERE A.RandomV > B.RandomV";

    private static void runDatabaseManager(Scanner scanner, DatabaseManager db, IndexManager index) {

        IndexManager usableIndex = (index != null && index.coversSelection(db)) ? index : null;

        System.out.println("Program is ready and waiting for SQL command.");
        System.out.println("Supported queries:");
        System.out.println("  " + EQUALITY_QUERY);
        System.out.println("  " + SORT_MERGE_QUERY);
        System.out.println("  " + GREATER_THAN_QUERY);
        if (usableIndex != null) {
            System.out.println("Index available on " + usableIndex.indexedPrefix
                    + "; you will be asked whether to use it.");
        } else if (index != null) {
            System.out.println("Index on " + index.indexedPrefix
                    + " is not on A or B, so queries run without it.");
        }
        System.out.println("Type BACK to return to the menu.");

        while (true) {
            System.out.print("\nSQL> ");
            if (!scanner.hasNextLine()) return;

            String command = scanner.nextLine().trim().replaceAll("\\s+", " ");
            if (command.endsWith(";")) command = command.substring(0, command.length() - 1).trim();

            if (command.isEmpty()) continue;

            // Back to main menu
            if (command.equalsIgnoreCase("BACK")
                    || command.equalsIgnoreCase("EXIT")
                    || command.equalsIgnoreCase("QUIT")) {
                return;
            }

            try {
                if (command.equalsIgnoreCase(SORT_MERGE_QUERY)) {
                    System.out.println("\nExecuting Sort-Merge Join:\n");
                    new SortMergeJoin(db).executeSortMergeJoin();
                } else if (command.equalsIgnoreCase(EQUALITY_QUERY)) {
                    if (usableIndex != null && readYesNo(scanner, "Use index on " + usableIndex.indexedPrefix + "?")) {
                        System.out.println("\nExecuting Index Nested Loop Join (hash index)...");
                        usableIndex.executeIndexEqualityJoin(db);
                    } else {
                        System.out.println("\nExecuting Hash-Based Join:\n");
                        db.executeHashJoin();
                    }
                } else if (command.equalsIgnoreCase(GREATER_THAN_QUERY)) {
                    if (usableIndex != null && readYesNo(scanner, "Use index on " + usableIndex.indexedPrefix + "?")) {
                        System.out.println("\nExecuting Index Nested Loop Join (array index)...");
                        usableIndex.executeIndexGreaterThanCount(db);
                    } else {
                        System.out.println("\nExecuting Block-Level Nested Loop Join...\n");
                        db.executeNestedLoopJoin();
                    }
                } else {
                    System.out.println("Invalid command.");
                }
            } catch (RuntimeException e) {
                System.out.println("Query failed: " + e.getMessage());
            }
        }
    }

    /** Prompts until the user enters y or n. End of input counts as no. */
    private static boolean readYesNo(Scanner scanner, String prompt) {
        while (true) {
            System.out.print(prompt + " (y/n): ");
            if (!scanner.hasNextLine()) return false;
            String answer = scanner.nextLine().trim();
            if (answer.equalsIgnoreCase("y") || answer.equalsIgnoreCase("yes")) return true;
            if (answer.equalsIgnoreCase("n") || answer.equalsIgnoreCase("no")) return false;
            System.out.println("Please enter y or n.");
        }
    }

    /** Prompts until the user enters an integer in [min, max]. Returns -1 if input ends. */
    private static int readInt(Scanner scanner, String prompt, int min, int max) {
        while (true) {
            System.out.print(prompt + " (" + min + "-" + max + "): ");
            if (!scanner.hasNextLine()) {
                return -1;
            }
            try {
                int value = Integer.parseInt(scanner.nextLine().trim());
                if (value >= min && value <= max) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
                // fall through to re-prompt
            }
            System.out.println("Please enter a whole number from " + min + " to " + max + ".");
        }
    }
}
