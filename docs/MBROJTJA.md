# Përgatitja për mbrojtjen individuale

Pyetje që ka gjasë të bëhen gjatë mbrojtjes, me përgjigje të shkurtra dhe vendin në kod.

---

## A. Networking dhe arkitektura Klient–Server (Java RMI)

**1. Çfarë është RMI dhe si e keni përdorur?**
Remote Method Invocation: klienti thërret metoda të një objekti që jeton në JVM-në e serverit sikur të ishte lokal.
Ndërfaqja `rmi/LabRemote extends Remote` përcakton metodat (`reserve`, `checkout`, `returnLoan`…); serveri e implementon
te `server/rmi/LabRmiService`, e eksporton me `UnicastRemoteObject.exportObject` dhe e regjistron në RMI Registry me emrin
`FshmnLabService` (porta 1099). Klienti (`client/RmiLabClient`) bën `getRegistry(host, 1099).lookup(...)` dhe merr një **stub**.

**2. Çfarë bën stub-i?**
Është proxy i gjeneruar dinamikisht: serializon argumentet, i dërgon te serveri, pret përgjigjen dhe e deserializon.
Duket si thirrje lokale, por çdo metodë deklaron `throws RemoteException`, sepse rrjeti mund të dështojë.

**3. Pse RMI dhe jo socket të drejtpërdrejtë?**
Me socket duhet të shkruajmë vetë protokollin, ndarjen e mesazheve dhe thread-et për çdo klient. RMI na jep thirrje të
tipizuara, serializim, thread-e dhe callback. Çmimi: funksionon vetëm Java me Java. Poshtë, RMI përdor vetë TCP,
prandaj mesazhet vijnë të plota dhe në rend.

**4. Në cilin thread ekzekutohet një thirrje në server?**
RMI runtime përdor thread-et e veta (në log: `RMI TCP Connection(N)`), pra disa klientë thërrasin `reserve`
**njëkohësisht**. Prandaj duhen `ReentrantLock` për intervalet dhe `Semaphore` për njësitë.
Testi `RmiIntegrationTest.fiveRmiClientsTwoAccepted`: 5 klientë, 2 mikroskopë → 2 pranohen.

**5. Po nëse vijnë shumë thirrje njëherësh?**
RMI krijon thread-e pa kufi. `LabRmiService` ka një `Semaphore` të drejtë me 64 leje: çdo thirrje merr një leje dhe e liron
në `finally`. Kush nuk merr leje brenda 5 sekondash merr `BUSY`. Testi: `overloadIsRejectedWithBusy`.

**6. Çfarë është callback-u dhe pse e keni përdorur?**
**Klienti eksporton vetë një objekt të largët** (`LabCallback`) dhe ia jep serverit me `subscribe(token, callback)`. Kur dikush
rezervon ose kthen, serveri thërret `callback.onEvent(...)` dhe ekranet e tjera përditësohen pa "polling".

**7. Si nuk e bllokon serverin një klient i ngadaltë ose i shkëputur?**
Njoftimet dërgohen nga një `ThreadPoolExecutor` i veçantë (`rmi-callback-N`) me radhë të kufizuar. Nëse callback-u hedh
`RemoteException`, abonenti hiqet. Lista është `CopyOnWriteArrayList` – iterim i sigurt ndërsa të tjerë shtohen ose hiqen.

**8. Si identifikohet klienti dhe si kontrollohen rolet?**
`login()` kthen një token 256-bit (`SecureRandom`); çdo metodë tjetër e merr si parametër të parë. `RequestDispatcher` e
verifikon te `SessionManager` dhe kontrollon rolin para shërbimit. Studenti që kërkon `USER_LIST` merr `FORBIDDEN`.

**9. A ka rrezik deserializimi me RMI?**
Po, është rrezik i njohur. Prandaj objekti eksportohet me `ObjectInputFilter`: pranohen vetëm tipat standardë, datat, stub-et RMI
dhe klasat tona. Testi `invalidRequests` dërgon një `java.awt.Point` dhe serveri e refuzon. Trafiku nuk është i enkriptuar;
për rrjet publik do të shtonim `SslRMIClientSocketFactory`/`SslRMIServerSocketFactory`.

---

## B. Multithreading dhe sinkronizimi

**10. Ku është race condition-i në këtë sistem?**
Te rezervimi: "gjej njësi të lirë" + "fut rezervimin" janë dy hapa. Dy thread-e mund të lexojnë të dy që njësia
X është e lirë para se ndonjëri ta ruajë → rezervim i dyfishtë.

**11. Si e zgjidhët?**
Me `ReentrantLock` për çdo lloj pajisjeje (`TypeLockManager`). Të dy hapat ekzekutohen nën lock dhe brenda një
transaksioni DB. Vetëm një thread për lloj mund të jetë në seksionin kritik.

**12. Pse jo `synchronized` në të gjithë metodën?**
`synchronized` në metodë do të serializonte rezervimet e TË GJITHA llojeve. Me lock për lloj, "Mikroskop" dhe
"Oshiloskop" rezervohen paralelisht. Gjithashtu `ReentrantLock` ofron `tryLock(timeout)` dhe fairness.

**13. Pse `fair = true`?**
Thread-et marrin lock-un sipas radhës së ardhjes – asnjë kërkesë nuk "vdes urie" (starvation). Kostoja është
pak më pak throughput, e pranueshme këtu.

**14. Pse `computeIfAbsent` për krijimin e lock-eve?**
Është atomik në `ConcurrentHashMap`. Me `if (!map.containsKey) map.put(new Lock)` dy thread-e mund të krijonin
dy lock-e të ndryshme për të njëjtin lloj – dhe sinkronizimi do të prishej.

**15. Ku përdoret Semaphore dhe pse?**
`UnitSemaphores`: një `Semaphore` për çdo lloj, lejet = njësitë fizikisht në raft. Huazimi kërkon leje
(`tryAcquire`), kthimi e liron (`release`). Semafori është mjeti natyral për "N burime identike". Gjithashtu në
`ConnectionPool` (maksimumi N lidhje me DB) dhe te `LabRmiService` (maksimumi 64 thirrje njëkohësisht).

**16. Pse edhe Lock edhe Semaphore?**
Kanë role të ndryshme: **Semafori** numëron pajisjet fizike *tani* (huazimi); **Lock-u** mbron konfliktet e
*intervaleve kohore* (rezervimi në të ardhmen). Semafori i refuzon kërkesat e tepërta pa prekur fare DB-në.

**17. A mund të ketë deadlock?**
Jo: (1) gjithmonë merret së pari semafori, pastaj lock-u – asnjëherë anasjelltas; (2) kthimi vetëm liron semaforin,
nuk pret kurrë; (3) lock-et merren me `tryLock(10 s)` – në rastin më të keq kërkesa merr `BUSY`; (4) një operacion
mban vetëm lock-un e një lloji.

**18. Çfarë ndodh nëse huazimi dështon pasi është marrë leja e semaforit?**
Blloku `finally` e liron lejen (`if (!success) semaphores.release(typeId)`) – përndryshe leja do të "rridhte" dhe
kapaciteti do të ulej përgjithmonë. → `LoanService#checkout`.

**19. Si e keni testuar konkurrencën?**
`CountDownLatch` si "pistoletë nisjeje": 5 thread-e përgatiten, presin te `go.await()`, pastaj nisen në të
njëjtin moment. Testi përsëritet 25 herë (`@RepeatedTest`). Testi i stresit (30 thread-e × 10) kontrollon
invariantin: asnjë njësi me dy rezervime që mbivendosen.

**20. Çfarë bën `volatile` te `Session.lastAccess`?**
Garanton dukshmërinë: shkrimi nga thread-i i një klienti shihet menjëherë nga thread-i `lab-scheduler` që pastron
sesionet e skaduara.

**21. Pse `AtomicLong` për numëruesit?**
`count++` nuk është atomik (lexim–modifikim–shkrim). `incrementAndGet()` përdor CAS dhe është i saktë nën konkurrencë pa lock.

**22. Si mbyllet serveri në mënyrë të rregullt?**
Shutdown hook → shërbimi hiqet nga Registry, serveri pret deri në 5 s që të mbarojnë thirrjet në vazhdim (merr të gjitha
lejet e semaforit të thirrjeve), pastaj ndalet scheduler-i dhe mbyllet pool-i i DB-së.

---

## C. Databaza dhe siguria

**23. Pse H2?**
Është relacionale, SQL standard, JDBC, transaksione ACID, por e ngulitur – nuk kërkon instalim serveri. Kodi
përdor vetëm JDBC, prandaj kalimi në PostgreSQL/MySQL kërkon vetëm URL-në dhe driver-in.

**24. Si e gjeni konfliktin e intervaleve në SQL?**
`[s1,e1)` dhe `[s2,e2)` mbivendosen ⇔ `s1 < e2 AND e1 > s2`. Njësia është e lirë nëse `NOT EXISTS` asnjë rezervim
`ACTIVE`/`IN_USE` që plotëson këtë kusht. → `ReservationDao#findFreeUnit`.

**25. Pse lock në aplikacion dhe jo vetëm transaksion DB?**
Në nivelin `READ COMMITTED`, dy transaksione mund të lexojnë të dy "e lirë" para se ndonjëri të bëjë commit (phantom).
Lock-u serializon check-then-act. Transaksioni garanton atomicitetin e shkrimeve në disa tabela dhe rollback.

**26. Si ruhen fjalëkalimet?**
PBKDF2-HMAC-SHA256, 100 000 iteracione, salt 16 bajt unik për çdo përdorues; formati
`pbkdf2-sha256$iter$salt$hash`. Krahasimi me `MessageDigest.isEqual` (kohë konstante). → `PasswordHasher`.

**27. Si mbroheni nga SQL Injection?**
Çdo pyetje përdor `PreparedStatement` me `?`; vlerat nuk bashkohen kurrë në tekstin SQL. → `db/Jdbc.java#bind`.

**28. Si mbroheni nga brute-force?**
`LoginThrottle`: pas 5 dështimeve radhazi, llogaria bllokohet 1 minutë. Për përdorues që s'ekziston verifikohet
një hash "bedel" që koha e përgjigjes të mos zbulojë nëse emri ekziston.

**29. Si funksionon autorizimi?**
Çdo route në `RequestDispatcher` ka bashkësinë e roleve të lejuara (`ALL`, `STAFF`, `ADMIN`). Përveç kësaj,
shërbimet kontrollojnë pronësinë (p.sh. studenti anulon/kthen vetëm të vetat).

---

## D. Logjika e biznesit

**30. Çfarë ndodh kur një pajisje kthehet e dëmtuar?**
Në një transaksion: huazimi → `RETURNED`, njësia → `MAINTENANCE` + `DAMAGED`, krijohet raport dëmtimi (`HIGH`) dhe
regjistrim mirëmbajtjeje, dhe rezervimet e ardhshme të asaj njësie zhvendosen në njësi të tjera të lira ose anulohen.
Leja e semaforit nuk kthehet derisa tekniku të përfundojë riparimin.

**31. Po nëse përdoruesi i mëparshëm nuk e ka kthyer pajisjen kur vjen tjetri ta marrë?**
`checkout` kontrollon statusin e njësisë së caktuar; nëse është ende `ON_LOAN`, kërkon një njësi tjetër që është
në raft dhe e lirë për pjesën e mbetur të intervalit, dhe e ricakton rezervimin.

**32. Po nëse përdoruesi nuk vjen fare?**
`lab-scheduler` çdo minutë i shënon `EXPIRED` rezervimet `ACTIVE` që kanë filluar para më shumë se 30 minutash –
kapaciteti lirohet për të tjerët.

**33. Si llogaritet shfrytëzimi?**
`orët e huazimit brenda periudhës / (njësi × orët e periudhës) × 100`. Huazimet që dalin jashtë periudhës
priten në kufij. → `ReportService#usage`.

---

## E. Pyetje "çka do të përmirësonit?"
* Klient ueb ose celular, me një REST API mbi të njëjtat shërbime.
* Njoftime me email kur një rezervim anulohet automatikisht.
* Replikim i serverit dhe DB e jashtme (PostgreSQL) me lock të shpërndarë, nëse do kishte disa instanca serveri.
* Rate limiting për IP dhe enkriptim i RMI-së me SSL.
