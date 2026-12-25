package fshmn.lab.rmi;

import java.rmi.Remote;
import java.rmi.RemoteException;
import java.util.Map;

/**
 * Objekt i largët që e eksporton <b>klienti</b> dhe e thërret <b>serveri</b> (RMI callback).
 * Përdoret për njoftime në kohë reale, p.sh. "student2 rezervoi Mikroskop optik".
 *
 * <p>Fushat e ngjarjes: {@code action} (p.sh. RESERVE), {@code actor} (përdoruesi), {@code text}
 * (përshkrim në shqip), {@code typeId} (nëse dihet) dhe {@code at} (koha ISO).</p>
 */
public interface LabCallback extends Remote {
    void onEvent(Map<String, Object> event) throws RemoteException;
}
