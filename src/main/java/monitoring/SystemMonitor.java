package monitoring;

import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

public class SystemMonitor {

    private static final int MAX_EVENTS = 80;
    private static final DateTimeFormatter TIME_FORMATTER = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final Deque<SystemEvent> RECENT_EVENTS = new ArrayDeque<>();

    private static volatile boolean enabled = true;

    private SystemMonitor() {
    }

    /** Turns event recording on or off (off for headless batch runs such as the benchmark). */
    public static void setEnabled(boolean on) {
        enabled = on;
    }

    public static void logEvent(String type, String message) {
        if (enabled) {
            record(type, message);
        }
    }

    private static synchronized void record(String type, String message) {
        RECENT_EVENTS.addFirst(new SystemEvent(LocalTime.now().format(TIME_FORMATTER), type, message));

        while (RECENT_EVENTS.size() > MAX_EVENTS) {
            RECENT_EVENTS.removeLast();
        }
    }

    public static synchronized List<SystemEvent> getRecentEvents() {
        return new ArrayList<>(RECENT_EVENTS);
    }
}
