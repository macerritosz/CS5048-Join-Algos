import java.util.Scanner;

public class Main {

    public static void main(String[] args) {

        DatabaseManager db = new DatabaseManager();

        Scanner scanner = new Scanner(System.in);

        System.out.println("Program is ready and waiting for SQL command.");

        while (true) {

            String command = scanner.nextLine().trim();

            // Exit command
            if (command.equalsIgnoreCase("EXIT")
                    || command.equalsIgnoreCase("QUIT")) {

                System.out.println("Program terminated.");
                break;
            }

            // Hash join case
            if (command.equalsIgnoreCase(
                    "SELECT A.Col1, A.Col2, B.Col1, B.Col2 FROM A, B WHERE A.RandomV = B.RandomV")) {

                System.out.println("\nExecuting Hash-Based Join:\n");

                db.executeHashJoin();
            }

            // Nested loop join case
            else if (command.equalsIgnoreCase(
                    "SELECT count(*) FROM A, B WHERE A.RandomV > B.RandomV")) {

                System.out.println("\nExecuting Block-Level Nested Loop Join...\n");

                db.executeNestedLoopJoin();
            }
            // Error / catch invalid
            else {

                System.out.println("Invalid command.");
            }
        }

        scanner.close();
    }
}