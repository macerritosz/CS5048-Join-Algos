Specification on Dataset: 

Generate 40-byte records with the structure B01-Rec001, Name001, address001, 0307...
where the ... is a seperator between records and the number at the end is randomly generated
from 1 through a configurable maximum (1-5000; default 5000).
Records remain 40 bytes even when file numbers use more than two digits.
For Dataset generate the same number of records of file for easier processing
Same number of files per dataset




How to compile and run code:
On windows powershell compile with:
1. be in the project directory (above src)
    run: javac -d out src\*.java
2. run the program with:
    java -cp out Main
   Run from the project directory: all dataset paths are relative to it.


How to use the program:
The program opens a numbered menu. Type the number and press Enter.

  1) Run database manager (SQL joins)
  2) Generate data
  3) Select two datasets to join
  4) Build index on a dataset
  5) Exit

Typical path:
1. (Optional) Option 2 - Generate data. You are asked for:
     - Number of datasets (1-26)
     - Files per dataset (1-1000)
     - Records per file (1-999)
     - Maximum RandomV (1-5000; each generated value is from 1 through this maximum)
   Datasets are named by letter starting at A, written to
     Dataset/GeneratedDataset-A/A1.txt, A2.txt, ...
     Dataset/GeneratedDataset-B/B1.txt, ...
   Each record is 40 bytes, e.g. A01-Rec001,Name001,address001,0307...
   WARNING: generation clears every GeneratedDataset-* folder under Dataset/
   before writing the new datasets. For example, generating 1 dataset after
   generating 2 removes the old B dataset, and generating fewer files removes
   leftover higher-numbered files. Other folders and files under Dataset/ are
   left untouched.
   Skip this step to use the datasets already in Dataset/.

2. Option 3 - Select two datasets to join.
   Every folder in Dataset/ is listed with its file and record counts.
   Pick the first dataset (A in the queries) and a different second one (B).
   Both must have the same number of files and records per file.

3. (Optional) Option 4 - Build index on a dataset.
   Pick one dataset; builds a hash index and an array index on RandomV
   and prints record count, distinct RandomV values and build time.

4. Option 1 - Run database manager. Requires step 2. Enter one of:
     SELECT A.Col1, A.Col2, B.Col1, B.Col2 FROM A, B WHERE A.RandomV = B.RandomV
        (hash join; results also written to HashJoinOutput.txt)
     SELECT A.Col1, A.Col2, B.Col1, B.Col2 FROM A, B WHERE A.RandomV = B.RandomV USING SORT-MERGE JOIN
        (external sort-merge join; results also written to SortMergeJoinOutput.txt)
     SELECT count(*) FROM A, B WHERE A.RandomV > B.RandomV
        (block-level nested loop join)
   The `USING SORT-MERGE JOIN` suffix selects sort-merge explicitly. The plain
   equality query continues to run the hash join (or prompts to use an available index).
   Type BACK (or EXIT / QUIT) to return to the menu.

5. Option 5 - Exit.


Section 2:
Hash join and nested Join should be working.

Section 3:
1) Did linear search for hash-join
2) Added output to external file .txt file in working directory for Hash Join.


TODO:

Nested-loop join - both go over code 
Hash join -  both go over code
Index nested-loop  join - Marco

Todo:
Make a size of datasets of 100s to join them.
Generate larger datasets : maybe size of 500
Create the test class to test the algos: - Dani
	Test class realistically will only have variables to store the test results. 
Tests: Worst case, best case, average case, dataset size, number of comparisons

Slides:
Slide for explaining size of datasets
Each get a slide explaining algorithm with factual running time, its pseudocode(?)
Each gets slide with our test results, and different variations
