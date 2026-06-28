package vn.huflit.mosspm.experiments;

import vn.huflit.mosspm.common.ExperimentConfig;
import vn.huflit.mosspm.core.ExtendedChusp;
import vn.huflit.mosspm.core.MosSpm;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.FileReader;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Path;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Thuc nghiem 1: Danh gia tinh dung dan cua MOS-SPM tren du lieu tinh.
 *
 * <p>Mo phong dataset tinh (BATCH_SIZE = toan bo dataset, 1 cua so) va so sanh so luong
 * mau giua MOS-SPM va Extended CHUSP voi MAX_LENGTH thay doi (1, 2, 3).
 */
public final class CorrectnessExperiment {

    private static final String[] DATASETS = {"sign", "bms1", "bible", "leviathan"};
    private static final int[] MAX_LENGTHS = {1, 2, 3};

    public static void main(String[] args) throws IOException {
        new CorrectnessExperiment().run();
    }

    public void run() throws IOException {
        Path outDir = ExperimentConfig.outputDir(new java.util.Properties());
        String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
        Path tempCfg = outDir.resolve("__tmp_correctness.properties");
        Path summary = outDir.resolve("experiment_correctness_" + timestamp + ".txt");

        System.out.println("=======================================================================");
        System.out.println("THUC NGHIEM 1: TINH DUNG DAN CUA MOS-SPM SO VOI EXTENDED CHUSP");
        System.out.println("Mo phong du lieu tinh: 1 cua so, kich thuoc lo = toan bo dataset");
        System.out.println("=======================================================================\n");

        Map<String, Map<String, Map<Integer, Integer>>> results = new LinkedHashMap<>();
        for (String dataset : DATASETS) {
            Map<String, Map<Integer, Integer>> perAlgo = new LinkedHashMap<>();
            perAlgo.put("ExtendedCHUSP", new LinkedHashMap<>());
            perAlgo.put("MOS_SPM", new LinkedHashMap<>());
            results.put(dataset, perAlgo);

            for (int length : MAX_LENGTHS) {
                System.out.println(">>> Dataset: " + dataset.toUpperCase()
                        + " | MAX_LENGTH (L) = " + length + " <<<");

                writeStaticConfig(tempCfg, dataset, length);

                System.out.print("  - Running Extended CHUSP... ");
                new ExtendedChusp().runAlgorithm(tempCfg.toString());
                int countChusp = extractPatternCount(outDir.resolve("extended_chusp_" + dataset + ".txt"));
                results.get(dataset).get("ExtendedCHUSP").put(length, countChusp);
                System.out.println("Found: " + countChusp + " patterns.");

                System.out.print("  - Running MOS-SPM...        ");
                new MosSpm().runAlgorithm(tempCfg.toString());
                int countMos = extractPatternCount(outDir.resolve("mos_spm_" + dataset + ".txt"));
                results.get(dataset).get("MOS_SPM").put(length, countMos);
                System.out.println("Found: " + countMos + " patterns.");
            }
            System.out.println("-----------------------------------------------------------------------");
        }

        printTable(results);
        saveSummary(results, summary);
        System.out.println("Bao cao tong hop: " + summary);

        try { java.nio.file.Files.deleteIfExists(tempCfg); } catch (IOException ignored) { }
    }

    private void writeStaticConfig(Path tempCfg, String dataset, int maxLength) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(tempCfg.toFile()))) {
            bw.write("DATASET_NAME=" + dataset + "\n");
            bw.write("DATASET_PATH=datasets/" + dataset + ".txt\n");
            bw.write("DATASET_PATH_UTIL=datasets/" + dataset + "_util.txt\n");

            bw.write("MIN_SUP=" + getMinSup(dataset) + "\n");
            bw.write("MIN_UTIL=" + getMinUtil(dataset) + "\n");
            bw.write("MAX_REG=" + getMaxReg(dataset) + "\n");
            bw.write("MAX_LENGTH=" + maxLength + "\n");

            // Ep batch size = toan bo dataset de mo phong tinh.
            bw.write("BATCH_SIZE=" + getDatasetSize(dataset) + "\n");
            bw.write("NUM_BATCH_IN_WINDOW=1\n");

            bw.write("TOTAL_RUNS=1\n");
            bw.write("WARM_UP_RUNS=0\n");
        }
    }

    private static double getMinSup(String dataset) {
        switch (dataset) {
            case "sign": return 150;
            case "bms1": return 200;
            case "bible": return 400;
            case "leviathan": return 100;
            default: return 100;
        }
    }

    private static double getMinUtil(String dataset) {
        switch (dataset) {
            case "sign": return 10000.0;
            case "bms1": return 8000.0;
            case "bible": return 20000.0;
            case "leviathan": return 9000.0;
            default: return 10000.0;
        }
    }

    private static int getMaxReg(String dataset) {
        switch (dataset) {
            case "sign": return 730;
            case "bms1": return 59601;
            case "bible": return 36369;
            case "leviathan": return 5834;
            default: return 99999;
        }
    }

    /** Tong so chuoi cua moi dataset (dat batch size de mo phong dataset tinh). */
    private static int getDatasetSize(String dataset) {
        switch (dataset) {
            case "sign": return 730;
            case "bms1": return 59601;
            case "bible": return 36369;
            case "leviathan": return 5834;
            default: return 99999;
        }
    }

    private static int extractPatternCount(Path outputFile) {
        int patterns = 0;
        try (BufferedReader br = new BufferedReader(new FileReader(outputFile.toFile()))) {
            String line;
            while ((line = br.readLine()) != null) {
                if (line.contains("Total Patterns:")) {
                    Matcher m = Pattern.compile("Total Patterns:\\s+(\\d+)").matcher(line);
                    if (m.find()) patterns = Integer.parseInt(m.group(1));
                }
            }
        } catch (IOException e) {
            System.err.println("  Khong tim thay file: " + outputFile);
        }
        return patterns;
    }

    private static void printTable(Map<String, Map<String, Map<Integer, Integer>>> results) {
        System.out.println("\nBANG 1: SO LUONG MAU TIM DUOC (MOS-SPM vs Extended CHUSP)");
        System.out.println(String.format("%-15s | %-25s | %-25s", "Dataset", "Extended CHUSP", "MOS-SPM"));
        System.out.println(String.format("%-15s | %-7s %-7s %-7s | %-7s %-7s %-7s",
                "", "L=1", "L=2", "L=3", "L=1", "L=2", "L=3"));
        System.out.println("-----------------------------------------------------------------------");

        for (String dataset : DATASETS) {
            Map<Integer, Integer> chuspRes = results.get(dataset).get("ExtendedCHUSP");
            Map<Integer, Integer> mosRes = results.get(dataset).get("MOS_SPM");
            System.out.println(String.format("%-15s | %-7d %-7d %-7d | %-7d %-7d %-7d",
                    dataset.toUpperCase(),
                    chuspRes.getOrDefault(1, 0), chuspRes.getOrDefault(2, 0), chuspRes.getOrDefault(3, 0),
                    mosRes.getOrDefault(1, 0), mosRes.getOrDefault(2, 0), mosRes.getOrDefault(3, 0)));
        }
        System.out.println("=======================================================================\n");
    }

    private static void saveSummary(Map<String, Map<String, Map<Integer, Integer>>> results, Path outFile) throws IOException {
        try (BufferedWriter bw = new BufferedWriter(new FileWriter(outFile.toFile()))) {
            bw.write("=======================================================================\n");
            bw.write("BAO CAO THUC NGHIEM 1: TINH DUNG DAN\n");
            bw.write("Thoi gian: " + new SimpleDateFormat("dd/MM/yyyy HH:mm:ss").format(new Date()) + "\n");
            bw.write("=======================================================================\n\n");

            bw.write("1. THONG SO CAU HINH CHO TUNG DATASET (mo phong tinh toan cuc)\n");
            bw.write(String.format("%-12s | %-10s | %-12s | %-10s | %-12s\n",
                    "Dataset", "MIN_SUP", "MIN_UTIL", "MAX_REG", "BATCH_SIZE"));
            bw.write("-----------------------------------------------------------------------\n");
            for (String dataset : DATASETS) {
                bw.write(String.format("%-12s | %-10.1f | %-12.1f | %-10d | %-12d\n",
                        dataset.toUpperCase(),
                        getMinSup(dataset),
                        getMinUtil(dataset),
                        getMaxReg(dataset),
                        getDatasetSize(dataset)));
            }
            bw.write("\n\n");

            bw.write("2. BANG SO LUONG MAU TIM DUOC\n");
            bw.write(String.format("%-15s | %-25s | %-25s\n", "Dataset", "Extended CHUSP", "MOS-SPM"));
            bw.write(String.format("%-15s | %-7s %-7s %-7s | %-7s %-7s %-7s\n",
                    "", "L=1", "L=2", "L=3", "L=1", "L=2", "L=3"));
            bw.write("-----------------------------------------------------------------------\n");

            for (String dataset : DATASETS) {
                Map<Integer, Integer> chuspRes = results.get(dataset).get("ExtendedCHUSP");
                Map<Integer, Integer> mosRes = results.get(dataset).get("MOS_SPM");
                bw.write(String.format("%-15s | %-7d %-7d %-7d | %-7d %-7d %-7d\n",
                        dataset.toUpperCase(),
                        chuspRes.getOrDefault(1, 0), chuspRes.getOrDefault(2, 0), chuspRes.getOrDefault(3, 0),
                        mosRes.getOrDefault(1, 0), mosRes.getOrDefault(2, 0), mosRes.getOrDefault(3, 0)));
            }
            bw.write("=======================================================================\n");
        }
    }
}
