package fshmn.lab.rmi;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Ndërfaqja e largët (Java RMI) e shërbimit të laboratorit.
 *
 * <p>Klienti merr një <i>stub</i> nga RMI Registry (emri {@link #BINDING}) dhe thërret metodat sikur të ishin
 * lokale; RMI kujdeset për serializimin e argumenteve, transportin në rrjet dhe ekzekutimin në server.</p>
 *
 * <ul>
 *   <li>Çdo metodë merr {@code token}-in e sesionit (marrë nga {@link #login}); serveri e verifikon dhe kontrollon
 *       rolin para çdo veprimi.</li>
 *   <li>Vlerat e kthyera janë struktura standarde të serializueshme ({@code Map}, {@code List}, {@code String},
 *       {@code Long}, {@code Double}, {@code Boolean}); datat vijnë si tekst ISO-8601.</li>
 *   <li>Gabimet e domenit vijnë si {@link fshmn.lab.common.LabException} (e serializueshme) me kod gabimi,
 *       p.sh. {@code NOT_AVAILABLE} kur nuk ka njësi të lira.</li>
 *   <li>Serveri e ekzekuton çdo thirrje RMI në një thread të vetin; konfliktet i zgjidhin Lock-u për
 *       intervalet dhe Semaphore për njësitë në raft.</li>
 * </ul>
 */
public interface LabRemote extends Remote {

    /** Emri me të cilin shërbimi regjistrohet në RMI Registry. */
    String BINDING = "FshmnLabService";

    /** Porta e parazgjedhur e RMI Registry. */
    int DEFAULT_PORT = 1099;

    // ------------------------------------------------------------------ sesioni

    /** Identifikimi; kthen {@code {token, user}}. */
    Map<String, Object> login(String username, String password) throws RemoteException;

    void logout(String token) throws RemoteException;

    Map<String, Object> ping() throws RemoteException;

    // ------------------------------------------------------------------ katalogu dhe disponueshmëria

    List<Map<String, Object>> listEquipmentTypes(String token, String search) throws RemoteException;

    /** Detajet e një lloji pajisjeje + njësitë fizike + lejet aktuale të semaforit. */
    Map<String, Object> getEquipmentType(String token, long typeId) throws RemoteException;

    Map<String, Object> checkAvailability(String token, long typeId, LocalDateTime start, LocalDateTime end)
            throws RemoteException;

    // ------------------------------------------------------------------ rezervimi

    /** Rezervon një njësi për intervalin [start, end). Hedh NOT_AVAILABLE kur s'ka njësi të lira. */
    Map<String, Object> reserve(String token, long typeId, LocalDateTime start, LocalDateTime end, String purpose)
            throws RemoteException;

    Map<String, Object> cancelReservation(String token, long reservationId) throws RemoteException;

    List<Map<String, Object>> myReservations(String token, boolean includeHistory) throws RemoteException;

    // ------------------------------------------------------------------ huazimi dhe kthimi

    Map<String, Object> checkout(String token, long reservationId) throws RemoteException;

    Map<String, Object> walkIn(String token, long typeId, int hours, String purpose) throws RemoteException;

    /** Kthimi i pajisjes; {@code condition} ∈ {GOOD, FAIR, DAMAGED}. */
    Map<String, Object> returnLoan(String token, long loanId, String condition, String notes) throws RemoteException;

    List<Map<String, Object>> myLoans(String token, boolean includeHistory) throws RemoteException;

    // ------------------------------------------------------------------ mirëmbajtja

    Map<String, Object> reportDamage(String token, long unitId, String description, String severity)
            throws RemoteException;

    // ------------------------------------------------------------------ të përgjithshme

    /**
     * Thirrje e përgjithshme për çdo veprim të protokollit (p.sh. raportet, administrimi), me të dhënat si
     * {@code Map}. Kthen {@code Map}, {@code List} ose vlerë të thjeshtë.
     */
    Object execute(String token, String action, Map<String, Object> data) throws RemoteException;

    // ------------------------------------------------------------------ njoftimet live (callback)

    /**
     * Abonon klientin për njoftime live: serveri do të thërrasë {@link LabCallback#onEvent} sa herë që dikush
     * rezervon, kthen, raporton dëmtim etj. Ky është komunikim në dy drejtime: serveri bëhet "klient" i
     * objektit të largët të klientit.
     */
    void subscribe(String token, LabCallback callback) throws RemoteException;

    void unsubscribe(LabCallback callback) throws RemoteException;
}
