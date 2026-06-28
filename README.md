# HUFLIT MOS-SPM (H2025-01)

Ma nguon va du lieu thuc nghiem cua de tai nghien cuu khoa hoc cap truong nam 2025
tai **Truong Dai hoc Ngoai ngu - Tin hoc TP.HCM (HUFLIT)** — ma de tai
**H2025-01**.

Chu de: **Khai pha mau tuan tu da muc tieu tren du lieu luong (Multi-Objective
Stream Sequential Pattern Mining — MOS-SPM)**. De tai de xuat thuat toan MOS-SPM
khai pha cac mau tuan tu thoa dong thoi ba muc tieu — *ho tro* (support), *huu
ich* (utility) va *do thuong xuyen* (regularity) — tren mo hinh cua so truot
(sliding window).

---

## 1. Cau truc thu muc

```
huflit-mos-spm-h2025-01/
├── pom.xml                       # Cau hinh Maven
├── LICENSE                       # Giay phep MIT
├── README.md                     # Tai lieu nay
├── configs/                      # File cau hinh thuc nghiem (.properties)
│   ├── sign.properties
│   ├── bible.properties
│   ├── leviathan.properties
│   ├── bms1.properties
│   ├── kosarak.properties
│   └── sample.properties
├── datasets/                     # Du lieu dau vao (dinh dang SPMF)
│   ├── sign.txt        sign_util.txt
│   ├── bible.txt       bible_util.txt
│   ├── leviathan.txt   leviathan_util.txt
│   ├── bms1.txt        bms1_util.txt
│   └── sample.txt      sample_util.txt
├── results/                      # Ket qua sinh ra khi chay (khong push len git)
├── scripts/                      # Script tien ich Windows/macOS/Linux
│   ├── build.ps1 / build.sh
│   ├── run_all.ps1 / run_all.sh
│   └── run_experiment.ps1 / run_experiment.sh
└── src/main/java/vn/huflit/mosspm/
    ├── App.java                  # Diem vao dispatcher
    ├── common/
    │   └── ExperimentConfig.java # Doc cau hinh & thu muc ket qua
    ├── core/                     # Cac thuat toan
    │   ├── MosSpm.java                  # Thuat toan de xuat (MOS-SPM)
    │   ├── ExtendedChusp.java           # Baseline tinh: Extended CHUSP
    │   └── ExtendedRStreamHusp.java     # Baseline luong: Extended R-StreamHUSP
    └── experiments/              # 5 kich ban thuc nghiem
        ├── CorrectnessExperiment.java
        ├── StreamRuntimeExperiment.java
        ├── WindowMemoryExperiment.java
        ├── BatchTuningExperiment.java
        └── RegularityExperiment.java
```

---

## 2. Yeu cau he thong

| Cong cu          | Phien ban     | Ghi chu                                |
| ---------------- | ------------- | -------------------------------------- |
| JDK              | 11 tro len    | Da kiem thu voi OpenJDK 17             |
| Maven            | 3.6 tro len   | Dung de build & dong goi JAR           |
| RAM              | >= 4 GB       | Voi dataset lon co the can 8 GB        |
| He dieu hanh     | Windows 10/11 hoac macOS 11+ / Linux | |

Kiem tra:

```bash
java -version
mvn -v
```

---

## 3. Build du an

### Windows (PowerShell)

```powershell
.\scripts\build.ps1
```

### macOS / Linux

```bash
chmod +x scripts/*.sh
./scripts/build.sh
```

Sau khi build thanh cong, file JAR thuc thi se nam tai
`target/huflit-mos-spm.jar`.

Build truc tiep bang Maven:

```bash
mvn clean package
```

---

## 4. Chay thuc nghiem

### 4.1. Chay tat ca 5 kich ban thuc nghiem

```bash
# Windows
.\scripts\run_all.ps1

# macOS / Linux
./scripts/run_all.sh

# Hoac dung Java truc tiep
java -Xmx4g -jar target/huflit-mos-spm.jar exp-all
```

Ket qua tong hop cua moi thuc nghiem se duoc luu trong thu muc `results/`
voi ten dang `experiment_<ten>_<timestamp>.txt`.

### 4.2. Chay tung kich ban thuc nghiem

| Kich ban             | Lenh                                     | Muc dich                                                          |
| -------------------- | ---------------------------------------- | ----------------------------------------------------------------- |
| Thuc nghiem 1        | `exp-correctness`                        | Danh gia tinh dung dan cua MOS-SPM so voi Extended CHUSP          |
| Thuc nghiem 2        | `exp-stream-runtime`                     | Thoi gian thuc thi tren luong khi `MIN_SUP` thay doi              |
| Thuc nghiem 3        | `exp-window-memory`                      | Bo nho su dung khi `NUM_BATCH_IN_WINDOW` thay doi                 |
| Thuc nghiem 4        | `exp-batch-tuning`                       | Anh huong cua `BATCH_SIZE` va `NUM_BATCH_IN_WINDOW` (MOS-SPM)     |
| Thuc nghiem 5        | `exp-regularity`                         | So sanh khi `MAX_REG` thay doi                                    |

Vi du:

```bash
java -jar target/huflit-mos-spm.jar exp-correctness
```

hoac qua script:

```powershell
.\scripts\run_experiment.ps1 exp-stream-runtime
```

### 4.3. Chay thuat toan don le

Chay MOS-SPM hoac mot baseline tren mot cau hinh cu the:

```bash
java -jar target/huflit-mos-spm.jar mos-spm   configs/sign.properties
java -jar target/huflit-mos-spm.jar chusp     configs/bible.properties
java -jar target/huflit-mos-spm.jar rstream   configs/leviathan.properties
```

Output dang `results/mos_spm_<dataset>.txt`,
`results/extended_chusp_<dataset>.txt`, `results/rstream_husp_<dataset>.txt`.

---

## 5. Cau hinh thuc nghiem

Moi file `.properties` trong `configs/` mo ta mot kich ban. Cac khoa chinh:

| Khoa                   | Y nghia                                                  |
| ---------------------- | -------------------------------------------------------- |
| `DATASET_NAME`         | Ten ngan dung khi dat ten file ket qua                   |
| `DATASET_PATH`         | Duong dan toi file du lieu chuoi (dinh dang SPMF)        |
| `DATASET_PATH_UTIL`    | Duong dan toi file gia tri huu ich cua item              |
| `MIN_SUP`              | Nguong ho tro (so chuoi toi thieu)                       |
| `MIN_UTIL`             | Nguong huu ich toi thieu                                 |
| `MAX_REG`              | Khoang cach toi da giua hai lan xuat hien lien tiep      |
| `MAX_LENGTH`           | Do dai mau toi da                                        |
| `BATCH_SIZE`           | So chuoi moi lo                                          |
| `NUM_BATCH_IN_WINDOW`  | So lo trong mot cua so truot                             |
| `TOTAL_RUNS`           | Tong so lan chay (mac dinh 1)                            |
| `WARM_UP_RUNS`         | So lan warm-up khong tinh khi do hieu nang (mac dinh 0)  |
| `OUTPUT_DIR`           | Thu muc ket qua, mac dinh `results`                      |

Duong dan tuong doi tinh tu thu muc goc du an. Khi chay `java -jar`, hay
chay tu thu muc goc de cac duong dan trong `.properties` van hop le.

---

## 6. Dinh dang dataset (SPMF)

Moi dong dai dien mot chuoi (sequence). Vi du:

```
1 3 4 -1 1 4 -1 1 -1 -2
```

- Cac so duong la item id trong cung mot itemset.
- `-1` ket thuc mot itemset.
- `-2` ket thuc chuoi.

File utility tuong ung (vi du `sample_util.txt`) chua ba cot ngan cach bang
dau phay: `item_id, internal_utility, external_utility`. Hoac hai cot:
`item_id, utility`.

---

## 7. Cac dataset tham khao

| Ten              | So chuoi  | Nguon                                                    |
| ---------------- | --------- | -------------------------------------------------------- |
| SIGN             | 730       | [SPMF](https://www.philippe-fournier-viger.com/spmf/)    |
| BMS1             | 59,601    | KDD CUP 2000 - BMS-Webview-1                             |
| BIBLE            | 36,369    | The King James Bible (SPMF)                              |
| LEVIATHAN        | 5,834     | Leviathan by T. Hobbes (SPMF)                            |
| KOSARAK          | ~990,000  | Hungarian portal click-stream (SPMF) - khong di kem repo |

Cac dataset di kem da chuyen sang dinh dang SPMF chuan. Dataset KOSARAK do
kich thuoc lon nen khong duoc luu trong repo; nguoi dung tai thu cong va dat
vao `datasets/kosarak.txt` + `datasets/kosarak_util.txt`.

---

## 8. Giay phep

Du an phat hanh duoi giay phep [MIT](LICENSE). Khi su dung lai trong cac cong
trinh khoa hoc, vui long trich dan de tai NCKH cap truong HUFLIT
**H2025-01**.

---

## 9. Tac gia & lien he

- Chu nhiem de tai: **Tran Minh Thai**
- Don vi: **Truong Dai hoc Ngoai ngu - Tin hoc TP.HCM (HUFLIT)**
- Email: <thaitm@huflit.edu.vn>
- Repo: <https://github.com/tran-minh-thai/huflit-mos-spm-h2025-01>

Moi gop y ve thuat toan, cau hinh thuc nghiem hay cai dat xin gui qua *issue*
hoac email tac gia.
