# Sistemi për Menaxhimin e Pajisjeve Laboratorike – FSHMN

Projekt në lëndën **Programim i Distribuar** – Java 17+, arkitekturë **Klient–Server** me **Java RMI**
(objekte të largëta + callback për njoftime live), klient grafik **Swing**,
**multithreading** dhe **sinkronizim** (Lock + Semaphore), databazë relacionale **H2**.

**Qëllimi:** evidencimi, rezervimi, huazimi dhe mirëmbajtja e pajisjeve të laboratorëve të FSHMN-së.

Studentët shohin cilat pajisje janë të lira, i rezervojnë për një interval kohor, i marrin dhe i kthejnë. Teknikët
regjistrojnë dorëzimet, dëmtimet dhe riparimet, ndërsa administratori menaxhon përdoruesit, katalogun dhe raportet.
Kur disa përdorues kërkojnë të njëjtën pajisje njëkohësisht, asnjë njësi nuk rezervohet dy herë: nëse 5 përdorues
kërkojnë 2 pajisje për të njëjtin interval, pranohen vetëm 2.

**Rrjedha e punës:** `Inventari → Disponueshmëria → Rezervimi → Huazimi → Kthimi / Mirëmbajtja`

---

## 1. Nisja e shpejtë

Kërkesa: **JDK 17 ose më i ri** (testuar me JDK 24). Maven nuk është i domosdoshëm.

```powershell
.\lab.ps1 test        # shkarkon varësitë (njëherë), kompilon dhe ekzekuton testet
.\lab.ps1 server      # nis serverin RMI në portën 1099 (databaza: .\data\labdb.mv.db)
.\lab.ps1 gui         # në një dritare tjetër: KLIENTI GRAFIK (Java Swing)
.\lab.ps1 client      # ose: klienti i konsolës
.\lab.ps1 demo        # TESTI KRYESOR mbi rrjet: 5 përdorues, 2 mikroskopë, i njëjti interval
```

Me Maven (p.sh. në IntelliJ): `mvn test`, `mvn package` → `java -jar target/lab-system.jar`.

Opsionet e serverit: `--port N` (parazgjedhur 1099), `--db PATH`, `--mem` (DB në memorie), `--max-calls N`, `--pool N`, `--no-demo`.
Klienti: `.\lab.ps1 client <host> <port>` – mund të lidhen sa klientë të doni nga kompjuterë të ndryshëm në rrjet.

### Llogaritë demonstruese (krijohen automatikisht në nisjen e parë)

| Përdoruesi | Fjalëkalimi | Roli |
|---|---|---|
| `admin` | `admin123` (ose `LAB_ADMIN_PASSWORD`) | Administrator |
| `teknik` | `teknik123` | Teknik laboratori |
| `prof` | `prof12345` | Përdorues |
| `student1` … `student5` | `student123` | Përdorues |

Katalogu demonstrues ka 4 laboratorë (Fizikë, Kimi, Biologji, Informatikë), 10 lloje pajisjesh dhe 34 njësi
(p.sh. *Mikroskop optik* me 2 njësi – për testin kryesor).

---

## 2. Përmbushja e rubrikës

| Kriteri | Pikët | Ku realizohet |
|---|---|---|
| Katalogu i pajisjeve | 5 | `CatalogService`, `CatalogDao` – laboratorë → lloje → njësi me kod inventari, status dhe gjendje fizike; kërkim; shtim/nxjerrje nga përdorimi |
| Rezervimi i pajisjeve | 7 | `ReservationService` – intervale `[fillim, fund)`, kontroll konfliktesh, disponueshmëri, orar vizual, anulim, lista e plotë për stafin, skadim automatik (no-show), limite për përdorues |
| Huazimi dhe kthimi | 8 | `LoanService` – marrja nga rezervimi, huazim i menjëhershëm, kthim me gjendje, vonesat (OVERDUE), zëvendësim automatik i njësisë së pakthyer |
| Mirëmbajtja | 5 | `MaintenanceService` – raporte dëmtimesh (LOW/MEDIUM/HIGH), riparim/kalibrim/inspektim, kosto, rishpërndarje e rezervimeve kur njësia del jashtë funksionit |
| Raportet e përdorimit | 5 | `ReportService` – inventari, shfrytëzimi (%) sipas llojit, mirëmbajtja/kostot, përdoruesit më aktivë, vonesat; grafikë dhe eksport CSV |
| Networking & Client–Server | 20 | **Java RMI:** `LabRemote` (ndërfaqe e largët), `LabRmiService` (Registry + `UnicastRemoteObject`), `RmiLabClient` (stub), `LabCallback` (callback server→klient), kufi thirrjesh, filtër deserializimi |
| Multithreading & Synchronization | 20 | Thread-et e RMI-së, `TypeLockManager` (ReentrantLock), `UnitSemaphores` (Semaphore), `LabRmiService` (Semaphore për thirrjet + `ThreadPoolExecutor` për njoftimet), `ConnectionPool` (Semaphore + BlockingQueue), `ConcurrentHashMap`, `ScheduledExecutorService`, `volatile`/`Atomic*` |
| Databaza dhe siguria | 10 | H2 + 9 tabela me FK/CHECK/UNIQUE, transaksione ACID, PreparedStatement; PBKDF2 + salt, sesione me token, role, bllokim pas 5 tentimeve, auditim |
| Testimi dhe dokumentimi | 5 | 62 teste JUnit 5 (testi kryesor ×25 dhe mbi RMI), ky README, `docs/MBROJTJA.md` |

---

## 3. Arkitektura

```
 ┌──────────────────┐       Java RMI (1099)        ┌─────────────────────────────────────────────┐
 │ Klienti grafik   │ ── stub.reserve(...) ──────▶ │ LabServer                                   │
 │ ConsoleClient    │                              │  ├─ LabRmiService (një thread për thirrje,  │
 │ ConcurrencyDemo  │ ◀── LabCallback.onEvent ──── │  │     Semaphore: max 64 njëkohësisht)      │
 │ (RmiLabClient)   │                              │  │     └─ RequestDispatcher (token → rol)   │
 └──────────────────┘                              │  ├─ rmi-callback-1..2  (njoftimet live)     │
        ×N klientë                                 │  └─ lab-scheduler      (punë periodike)     │
                                                   │                                             │
                                                   │  Shërbimet (logjika e biznesit)             │
                                                   │   Auth · Catalog · Reservation · Loan ·     │
                                                   │   Maintenance · Report                      │
                                                   │        │                │                   │
                                                   │  TypeLockManager   UnitSemaphores           │
                                                   │  (Lock për lloj)   (Semaphore për lloj)     │
                                                   │        │                                    │
                                                   │  DAO-t → Database → ConnectionPool → H2     │
                                                   └─────────────────────────────────────────────┘
```

### Struktura e kodit

```
src/main/java/fshmn/lab/
├── common/        Të përbashkëta: Json, Message, Protocol, ErrorCode, LabException, Log
├── rmi/           Ndërfaqet e largëta Java RMI: LabRemote, LabCallback
├── model/         Entitetet: User, Role, Laboratory, EquipmentType, EquipmentUnit,
│                  Reservation, Loan, DamageReport, MaintenanceRecord
├── server/
│   ├── LabServer, RequestDispatcher, ServerConfig
│   ├── rmi/            LabRmiService (implementimi RMI + callback), EventText
│   ├── concurrency/   TypeLockManager (Lock), UnitSemaphores (Semaphore)
│   ├── security/      PasswordHasher, SessionManager, Session, LoginThrottle
│   ├── service/       Auth/Catalog/Reservation/Loan/Maintenance/Report Service, BackgroundJobs
│   └── db/            Database, ConnectionPool, Jdbc, *Dao, DataSeeder
└── client/        LabApi (ndërfaqja), RmiLabClient (Java RMI),
    │              ConsoleClient, ConcurrencyDemo, TablePrinter
    └── gui/       Klienti grafik Swing: LabGuiClient (hyrja), MainFrame, DashboardPanel, CatalogPanel,
                   ReservationsPanel, LoansPanel, MaintenancePanel, ReportsPanel, AdminPanel,
                   Theme, Gui, Icons, FormDialog, IntervalPicker, ScheduleView (orari),
                   BarChart (grafikët), MessageTableModel
src/main/resources/schema.sql
src/test/java/fshmn/lab/   62 teste JUnit 5
```

---

### Klienti grafik (Swing)

`.\lab.ps1 gui [host] [port]` hap dritaren e hyrjes; klikimi i një llogarie demo plotëson fushat. Pastaj hapet dritarja
kryesore me menu anësore sipas rolit:

| Faqja | Kush e sheh | Çfarë bën |
|---|---|---|
| Ballina | të gjithë | 4 numra kryesorë, **4 hapat e punës** (gjej → rezervo → merr → kthe), rezervimet e ardhshme dhe **aktiviteti live** i laboratorit (RMI callback) |
| Katalogu | të gjithë | lista me kërkim të menjëhershëm + detajet e pajisjes; rezervim me zgjedhës dite/ore dhe **kontroll live të disponueshmërisë**; huazim i menjëhershëm, **orari vizual i 7 ditëve** për çdo njësi, raportim dëmtimi; stafi: njësi e re, mirëmbajtje, historik; admini: laborator/lloj i ri, nxjerrje nga përdorimi |
| Rezervimet | të gjithë | aktive / historik, marrja e pajisjes, anulimi; stafi sheh rezervimet e **të gjithëve** dhe regjistron dorëzimin |
| Huazimet | të gjithë | kthimi me gjendje (e mirë / mesatare / e dëmtuar); stafi sheh të gjitha huazimet e hapura |
| Mirëmbajtja | teknik, admin | 1) raportet e dëmtimeve → 2) mirëmbajtjet; fillimi dhe përfundimi i riparimit |
| Raportet | teknik, admin | 5 raporte me **grafik** + tabelë, periudha me një klik, eksport CSV |
| Administrimi | admin | përdoruesit, serveri live (thirrje RMI, lock-e, semaforë), auditimi |

Detaje UX: statuset me ngjyra në shqip, data të lexueshme ("nesër, 10:00"), butona aktivë vetëm kur veprimi
është i mundur, mesazhe kur tabela është bosh, njoftime që zhduken vetë, gabime brenda formularit,
tregues i lidhjes me serverin (kontrollohet çdo 10 s) dhe kthim te hyrja kur sesioni skadon ose serveri riniset.

**Thread-et në klient:** çdo thirrje në rrjet bëhet me `SwingWorker` në një thread sfondi dhe rezultati shfaqet në
Event Dispatch Thread, prandaj dritarja nuk ngrin. Njoftimet RMI vijnë në një thread të RMI-së dhe kalohen në EDT
me `SwingUtilities.invokeLater`.

## 4. Komunikimi klient–server (Java RMI)

Serveri krijon **RMI Registry** dhe regjistron një objekt të largët: `rmi://<host>:1099/FshmnLabService`.
Java RMI është **e vetmja** mënyrë komunikimi: klienti grafik, klienti i konsolës dhe demonstrimi përdorin të njëjtin
`RmiLabClient`.

```
 RmiLabClient ── lookup("FshmnLabService") ──▶ RMI Registry (1099)
      │                                              │
      │  stub.reserve(token, typeId, start, end)     ▼
      └──────────────────────────────────────▶ LabRmiService (UnicastRemoteObject.exportObject)
                                                     │ filtër klasash → Semaphore i thirrjeve
                                                     ▼
                                    RequestDispatcher.execute(...)
                                    token → rol → shërbim → Lock + Semaphore → DB
                                                     │ pas çdo ndryshimi
      LabCallback.onEvent(...)  ◀────────────────────┘ (thread-et rmi-callback-N)
      (objekt i largët i KLIENTIT)
```

| Klasa | Roli |
|---|---|
| `rmi/LabRemote` | Ndërfaqja e largët (`extends Remote`): `login`, `listEquipmentTypes`, `checkAvailability`, `reserve`, `cancelReservation`, `checkout`, `walkIn`, `returnLoan`, `reportDamage`, … + `execute(...)` për raportet dhe administrimin + `subscribe/unsubscribe` |
| `rmi/LabCallback` | Ndërfaqe e largët që e implementon **klienti**; serveri e thërret për njoftime live |
| `server/rmi/LabRmiService` | Implementimi: regjistrimi, kufiri i thirrjeve, abonentët (`CopyOnWriteArrayList`), dërgimi i njoftimeve |
| `client/RmiLabClient` | Merr stub-in, thërret metodat e largëta, eksporton callback-un |
| `client/LabApi` | Çfarë u duhet ekraneve nga serveri – i mban të pavarura nga detajet e RMI-së |

**Çfarë udhëton:** vetëm `String/Long/Double/Boolean/LocalDateTime/Map/List`; gabimet vijnë si `LabException` me kod:
`BAD_REQUEST, UNAUTHORIZED, FORBIDDEN, NOT_FOUND, CONFLICT, NOT_AVAILABLE, TOO_MANY_ATTEMPTS, BUSY, INTERNAL`.

| Grupi | Veprimet | Roli minimal |
|---|---|---|
| Sesioni | `PING`, `LOGIN`, `LOGOUT`, `WHOAMI`, `CHANGE_PASSWORD` | – / Përdorues |
| Katalogu | `LAB_LIST`, `TYPE_LIST`, `TYPE_GET` | Përdorues |
| | `UNIT_ADD`, `UNIT_HISTORY` | Teknik |
| | `LAB_CREATE`, `TYPE_CREATE`, `UNIT_RETIRE` | Admin |
| Rezervimet | `AVAILABILITY`, `RESERVE`, `RESERVATION_CANCEL`, `RESERVATION_MINE`, `RESERVATION_SCHEDULE` | Përdorues |
| | `RESERVATION_ALL` | Teknik |
| Huazimet | `LOAN_CHECKOUT`, `LOAN_WALKIN`, `LOAN_RETURN`, `LOAN_MINE` | Përdorues |
| | `LOAN_OPEN` | Teknik |
| Mirëmbajtja | `DAMAGE_REPORT` | Përdorues |
| | `DAMAGE_LIST`, `MAINT_START`, `MAINT_COMPLETE`, `MAINT_LIST` | Teknik |
| Raportet | `REPORT_INVENTORY`, `REPORT_USAGE`, `REPORT_MAINTENANCE`, `REPORT_TOP_USERS`, `REPORT_OVERDUE` | Teknik |
| Administrimi | `USER_CREATE`, `USER_LIST`, `USER_SET_ACTIVE`, `SERVER_STATS`, `AUDIT_LOG` | Admin |

**Mbrojtjet në shtresën e rrjetit**
* **Mbingarkesa:** RMI krijon thread-e pa kufi, ndaj `LabRmiService` lejon deri në 64 thirrje njëkohësisht (`--max-calls`)
  me një `Semaphore`; kush pret më shumë se 5 s merr `BUSY`.
* **Deserializimi:** `ObjectInputFilter` pranon vetëm klasat e nevojshme; çdo klasë tjetër refuzohet para se të krijohet.
* **Privatësia:** njoftimet live për studentët nuk përmbajnë emrin e përdoruesit tjetër; stafi i sheh emrat.
* **Kufizim i njohur:** trafiku RMI nuk është i enkriptuar, ndaj sistemi është për rrjetin e brendshëm të fakultetit.

**Nga kompjuterë të ndryshëm:** `.\lab.ps1 gui <IP-ja e serverit> 1099`. Porta 1099 duhet të jetë e hapur te serveri; për
njoftimet live, serveri duhet të arrijë edhe kompjuterin e klientit. Nëse serveri ka disa adresa rrjeti, zgjidhni njërën me
`-Djava.rmi.server.hostname=<IP>`.

---

## 5. Multithreading dhe sinkronizimi

### 5.1 Thread-et e serverit
| Thread | Mekanizmi | Roli |
|---|---|---|
| `RMI TCP Connection(N)` | RMI runtime + `Semaphore` (64 leje) | një thread për çdo thirrje të largët në vazhdim |
| `rmi-callback-N` | `ThreadPoolExecutor` (2 thread-e, radhë 1000) | dërgon njoftimet live te klientët |
| `lab-scheduler` | `ScheduledExecutorService` | çdo minutë: rezervimet e pamarra → `EXPIRED`, huazimet me afat të kaluar → `OVERDUE`, pastrimi i sesioneve |

### 5.2 Problemi: race condition në rezervim
Rezervimi është veprim **check-then-act**: (1) gjej një njësi pa rezervim në interval, (2) ruaj rezervimin.
Pa sinkronizim, 5 thread-e mund të shohin njëkohësisht të njëjtën njësi të lirë → rezervim i dyfishtë.

### 5.3 Zgjidhja – dy mekanizma, secili me rol të qartë

**① Lock për konfliktet e intervaleve** – `TypeLockManager`
* Një `ReentrantLock(fair = true)` për **çdo lloj pajisjeje**, i krijuar atomikisht me `ConcurrentHashMap.computeIfAbsent`.
* Seksioni kritik (kërkimi i njësisë së lirë + `INSERT`) ekzekutohet nën lock **dhe** brenda një transaksioni DB.
* *Granularitet i imët:* rezervimet për lloje të ndryshme ekzekutohen paralelisht.
* *Fair:* radhë FIFO, pa starvation. *`tryLock(timeout)`:* asnjë thread nuk pret përjetë (pa deadlock).

```java
return locks.withLock(typeId, () -> db.inTransaction(c -> {
    Optional<Long> unit = reservations.findFreeUnit(c, typeId, start, end, -1, false);
    if (unit.isEmpty()) throw new LabException(NOT_AVAILABLE, "...");
    long id = reservations.insert(c, user, typeId, unit.get(), start, end, ...);
    ...
}));
```

Konflikti i intervaleve (SQL): dy intervale `[s1,e1)` dhe `[s2,e2)` mbivendosen ⇔ `s1 < e2 AND e1 > s2`.
Intervalet ngjitur (10:00–12:00 dhe 12:00–14:00) **nuk** janë konflikt.

**② Semaphore për numrin e pajisjeve** – `UnitSemaphores`
* Një `Semaphore(fair)` për çdo lloj; **lejet = numri i njësive fizikisht në raft**.
* Huazimi: `tryAcquire()` → nëse s'ka leje, refuzim i menjëhershëm (pa prekur DB-në).
* Kthimi në gjendje të mirë: `release()`. Kthimi i dëmtuar / dërgimi në mirëmbajtje: leja nuk kthehet derisa të riparohet.
* Rendi **semafor → lock** dhe kthimi që vetëm liron, e bëjnë të pamundur deadlock-un.

**③ Mekanizma të tjerë**
* `ConnectionPool`: `Semaphore` (kufiri i lidhjeve) + `LinkedBlockingQueue` (lidhjet e lira).
* `SessionManager`, `LoginThrottle`: `ConcurrentHashMap` me operacione atomike (`compute`).
* `volatile` (`Session.lastAccess`, `LabServer.rmi`), `AtomicLong`/`AtomicInteger` për statistika.
* Përditësime të kushtëzuara në DB (`UPDATE … WHERE status = 'ACTIVE'`) – mbrojtje shtesë nga punët e sfondit.

### 5.4 Testi kryesor
> *Për dy pajisje të një lloji aplikojnë pesë përdorues për të njëjtin interval; pranohen maksimumi dy.*

* `ReservationConcurrencyTest.fiveUsersTwoUnitsSameInterval` – 5 thread-e nisen njëkohësisht me `CountDownLatch`;
  **përsëritet 25 herë**; verifikon: saktësisht 2 pranime, 3 refuzime `NOT_AVAILABLE`, njësi të ndryshme, 2 rreshta në DB.
* `RmiIntegrationTest.fiveRmiClientsTwoAccepted` – i njëjti test me **5 klientë RMI realë**.
* `LoanAndMaintenanceTest.concurrentWalkInsLimitedBySemaphore` – 5 huazime paralele, 2 njësi → semafori lejon vetëm 2.
* `ReservationConcurrencyTest.stressNoDoubleBooking` – 30 thread-e × 10 rezervime të rastësishme; asnjë njësi e rezervuar dy herë.
* Demonstrim live: `.\lab.ps1 demo` (serveri duhet të jetë i ndezur):

```
  student1  → REFUZUAR  ( 55 ms) NOT_AVAILABLE: Nuk ka njësi të lira të 'Mikroskop optik' …
  student2  → PRANUAR   ( 39 ms) rezervimi #2, njësia BIO-MIK-002
  student3  → REFUZUAR  ( 54 ms) NOT_AVAILABLE: …
  student4  → PRANUAR   ( 35 ms) rezervimi #1, njësia BIO-MIK-001
  student5  → REFUZUAR  ( 54 ms) NOT_AVAILABLE: …
Rezultati: 2 të pranuara, 3 të refuzuara.
```

---

## 6. Databaza

H2 (SQL standard, në skedar `data/labdb.mv.db`; pa instalim). Skema: `src/main/resources/schema.sql`.

```
laboratories 1──* equipment_types 1──* equipment_units 1──* reservations *──1 users
                                              │                 │
                                              ├──* loans ───────┘ (reservation_id)
                                              ├──* damage_reports ──* maintenance_records
audit_log (kush, çfarë, kur)
```

* **Integriteti:** `FOREIGN KEY`, `UNIQUE` (username, kodi i inventarit, lab+emri i llojit), `CHECK` (statuset, `end_time > start_time`, 1–720 orë).
* **Indekse:** `reservations(unit_id, start_time, end_time)` për kërkimin e konflikteve, `loans(status, due_at)`, etj.
* **Transaksione ACID:** çdo veprim që ndryshon disa tabela (p.sh. huazimi: njësia + rezervimi + huazimi + auditimi)
  bëhet në një transaksion; çdo gabim → `rollback`.

### Gjendjet
* Njësia: `AVAILABLE → ON_LOAN → AVAILABLE` · `AVAILABLE/ON_LOAN(dëmtuar) → MAINTENANCE → AVAILABLE | RETIRED`
* Rezervimi: `ACTIVE → IN_USE → COMPLETED` · `ACTIVE → CANCELLED | EXPIRED`
* Huazimi: `OPEN → OVERDUE → RETURNED`

---

## 7. Siguria

| Kërcënimi | Mbrojtja |
|---|---|
| Vjedhja e fjalëkalimeve nga DB | PBKDF2-HMAC-SHA256, 100 000 iteracione, salt 16 bajt unik; krahasim në kohë konstante |
| Brute-force | bllokim 1 minutë pas 5 tentimeve të dështuara (`LoginThrottle`) |
| Zbulimi i emrave të përdoruesve | i njëjti mesazh gabimi + verifikim "bedel" i hash-it edhe për përdorues inekzistentë |
| Qasje e paautorizuar | token sesioni 256-bit (`SecureRandom`), skadim pas 30 min mosaktiviteti; kontroll roli për çdo veprim |
| SQL Injection | vetëm `PreparedStatement` me parametra; validim i hyrjeve |
| Mbingarkesa e serverit | kufi thirrjesh të njëkohshme me `Semaphore`, pastaj `BUSY` |
| Objekte të rrezikshme nga rrjeti | `ObjectInputFilter` me listë klasash të lejuara |
| Rrjedhja e të dhënave të të tjerëve | studentët nuk shohin emrat e të tjerëve te orari dhe te njoftimet live |
| Gjurmueshmëria | `audit_log` për hyrje, rezervime, huazime, kthime, mirëmbajtje, ndryshime përdoruesish |
| Sekretet në kod | fjalëkalimi i DB-së dhe i admin-it nga variablat e mjedisit `LAB_DB_PASSWORD`, `LAB_ADMIN_PASSWORD` |

---

## 8. Testimi

`.\lab.ps1 test` (ose `mvn test`) – **62 teste**:

| Klasa | Çfarë teston |
|---|---|
| `ReservationConcurrencyTest` | testi kryesor ×25, mbivendosje e pjesshme/ngjitur, anulim, autorizim, validim, stres 300 kërkesa, disponueshmëri |
| `LoanAndMaintenanceTest` | huazim/kthim + semafori, marrje e hershme, 5 huazime paralele, kthim i dëmtuar + rishpërndarje, mirëmbajtje, dëmtim HIGH, vonesa, no-show, raporti i përdorimit |
| `SecurityTest` | identifikim, kredenciale të gabuara, bllokim pas 5 tentimeve, hash + salt, skadim sesioni, politika e fjalëkalimit, çaktivizim |
| `RmiIntegrationTest` | testi kryesor me 5 klientë RMI, 40 klientë paralelë, mbingarkesa (`BUSY`), rrjedha e plotë, siguria, filtri i klasave, rezervimet për stafin, callback-u live me privatësi |
| `JsonTest` | serializim, karakteret shqipe, hyrje të pavlefshme, lexues të tipizuar |

Testet përdorin DB në memorie dhe një orë të kontrollueshme (`MutableClock`) për të testuar skadimet dhe vonesat pa pritur.

---

## 9. Skenar demonstrimi (për mbrojtje)

1. `.\lab.ps1 server` – tregoni log-un: çdo rresht ka emrin e thread-it (`RMI TCP Connection(3)`, …).
2. `.\lab.ps1 demo` – testi kryesor live (2 pranime / 3 refuzime).
3. **Java RMI live:** hapni dy klientë grafikë (`.\lab.ps1 gui`), p.sh. `admin` dhe `student1`. Kur `student1`
   rezervon një pajisje, te `admin` njoftimi shfaqet menjëherë në Ballina → "Aktiviteti në laborator"
   (RMI callback nga serveri, pa rifreskim manual).
4. Klient si `student1`: Katalogu → zgjidhni pajisjen → **Rezervo** (disponueshmëria kontrollohet ndërsa ndryshoni
   orën) → Orari i 7 ditëve → **Huazo tani** → Huazimet → **Kthe pajisjen** si "E dëmtuar".
5. Klient si `teknik`: Mirëmbajtja → fillo riparimin → përfundo mirëmbajtjen → Raportet → eksport CSV.
6. Klient si `admin`: Administrimi → Serveri live – konkurrimi për lock, lejet e semaforëve, thirrjet RMI;
   regjistri i auditimit.
7. `.\lab.ps1 test` – të gjitha testet.

Shih edhe **[docs/MBROJTJA.md](docs/MBROJTJA.md)** – pyetje dhe përgjigje për mbrojtjen individuale.
