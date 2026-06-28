package vn.huflit.mosspm.common;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/**
 * Doc va xac thuc cau hinh thuc nghiem tu file .properties.
 *
 * <p>Cac khoa cau hinh:
 * <ul>
 *   <li>DATASET_NAME           - ten dataset (dung de dat ten file ket qua)</li>
 *   <li>DATASET_PATH           - duong dan file du lieu chuoi (SPMF format)</li>
 *   <li>DATASET_PATH_UTIL      - duong dan file gia tri huu ich cua item</li>
 *   <li>MIN_SUP, MIN_UTIL      - nguong ho tro va huu ich</li>
 *   <li>MAX_REG, MAX_LENGTH    - nguong do thuong xuyen va do dai mau</li>
 *   <li>BATCH_SIZE             - so chuoi moi lo</li>
 *   <li>NUM_BATCH_IN_WINDOW    - so lo trong cua so truot</li>
 *   <li>TOTAL_RUNS             - tong so lan chay (mac dinh 1)</li>
 *   <li>WARM_UP_RUNS           - so lan warm-up bo qua khi do (mac dinh 0)</li>
 *   <li>OUTPUT_DIR             - thu muc luu ket qua (mac dinh "results")</li>
 * </ul>
 */
public final class ExperimentConfig {

    public static final String DEFAULT_OUTPUT_DIR = "results";

    private ExperimentConfig() {}

    /** Doc cau hinh tu file ben ngoai. */
    public static Properties load(String configFilePath) throws IOException {
        Properties props = new Properties();
        try (BufferedReader br = new BufferedReader(new FileReader(configFilePath))) {
            props.load(br);
        }
        return props;
    }

    /** Lay thu muc ket qua, mac dinh la <code>results/</code>. */
    public static Path outputDir(Properties props) {
        String dir = props.getProperty("OUTPUT_DIR", DEFAULT_OUTPUT_DIR);
        Path p = Paths.get(dir);
        try {
            Files.createDirectories(p);
        } catch (IOException ignore) {
            // thu muc co the da ton tai - bo qua
        }
        return p;
    }

    /** Tien ich doc int co gia tri mac dinh. */
    public static int intOr(Properties props, String key, int defaultValue) {
        String v = props.getProperty(key);
        return v == null ? defaultValue : Integer.parseInt(v.trim());
    }
}
