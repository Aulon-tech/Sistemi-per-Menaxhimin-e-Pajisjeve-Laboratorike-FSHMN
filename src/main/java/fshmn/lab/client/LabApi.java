package fshmn.lab.client;

import fshmn.lab.common.Message;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Çfarë i duhet një klienti (grafik ose konsolë) nga serveri. Implementimi është {@link RmiLabClient} (Java RMI);
 * ndërfaqja i mban ekranet të pavarura nga detajet e rrjetit.
 */
public interface LabApi extends AutoCloseable {

    /** Ekzekuton një veprim të protokollit; kthen Map, List ose vlerë të thjeshtë. */
    Object call(String action, Message data) throws IOException;

    default Message callObject(String action, Message data) throws IOException {
        Object o = call(action, data);
        if (o instanceof Map<?, ?> m) {
            return Message.fromMap(m);
        }
        return new Message().put("value", o);
    }

    default List<Message> callList(String action, Message data) throws IOException {
        Object o = call(action, data);
        List<Message> out = new ArrayList<>();
        if (o instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    out.add(Message.fromMap(m));
                }
            }
        }
        return out;
    }

    Message login(String username, String password) throws IOException;

    void logout() throws IOException;

    Message currentUser();

    boolean isLoggedIn();

    @Override
    void close();

    /** Regjistron një dëgjues për njoftimet live (thirret në një thread të RMI-së, jo në EDT). */
    void addEventListener(Consumer<Message> listener) throws IOException;
}
