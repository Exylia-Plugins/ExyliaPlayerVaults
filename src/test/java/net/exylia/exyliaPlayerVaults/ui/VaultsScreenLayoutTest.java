package net.exylia.exyliaPlayerVaults.ui;

import net.exylia.lib.screen.Node;
import net.exylia.lib.screen.Screen;
import net.exylia.lib.screen.ScreenMarkup;
import net.exylia.lib.screen.ScreenSession;
import net.exylia.lib.screen.internal.Layout;
import net.exylia.lib.ui.UiEntry;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every view of /pv drawn with sample values (long words, as translations have them): everything clickable sits inside
 * the safe area of the 480x270 canvas, no clickable box overlaps another, no button is cut, and the screen stays inside
 * the display budget.
 */
class VaultsScreenLayoutTest {

    private static final Path FOLDER = Path.of("src/main/resources/screens");

    private static Map<String, Object> base(String view) {
        Map<String, Object> v = new HashMap<>();
        put(v, "view", view, "owner_name", "A_Very_Long_Name_16", "owner_id", "00000000-0000-0000-0000-000000000001",
                "vaults_unlocked", "12", "vaults_max", "27", "vaults_bought", "4", "vaults_rows", "6", "staff_view", "false",
                "search_query", "Enchanted Golden Apple", "search_hits", "14");
        return v;
    }

    private static void put(Map<String, Object> map, String... pairs) {
        for (int i = 0; i + 1 < pairs.length; i += 2) map.put(pairs[i], pairs[i + 1]);
    }

    /** {@code count} vaults of the owner, then the one for sale and locked ones up to {@code total}. */
    private static List<UiEntry> vaults(int count, int total, boolean staff) {
        List<UiEntry> rows = new ArrayList<>();
        for (int i = 1; i <= total; i++) {
            String template = i <= count ? (staff ? "admin" : "") : i == count + 1 && !staff ? "buy" : "locked";
            int used = i % 5 == 0 ? 54 : i % 7 == 0 ? 0 : 23;
            UiEntry.Builder row = UiEntry.of(i).template(template.isEmpty() ? null : template)
                    .with("vault_kind", template.isEmpty() ? "own" : template).with("vault_number", String.valueOf(i)).with("vault_owner", "00000000-0000-0000-0000-000000000001")
                    .with("vault_name", "Vault Of Many Wonders " + i).with("vault_icon", i % 2 == 0 ? "chest" : "ender_chest")
                    .with("vault_used", String.valueOf(used)).with("vault_size", "54").with("vault_free", String.valueOf(54 - used));
            if ("buy".equals(template)) row.with("vault_price", "$12,500,000");
            rows.add(row.build());
        }
        return rows;
    }

    private static List<UiEntry> hits(int count) {
        List<UiEntry> rows = new ArrayList<>();
        for (int i = 1; i <= count; i++) {
            rows.add(UiEntry.of(i).with("vault_number", String.valueOf(i)).with("vault_owner", "00000000-0000-0000-0000-000000000001")
                    .with("vault_name", "Vault Of Many Wonders " + i).with("vault_icon", "chest").with("vault_amount", "1,234").build());
        }
        return rows;
    }

    private static void check(String name, Map<String, Object> values, List<UiEntry> rows, String... expect) throws Exception {
        ScreenMarkup markup = ScreenMarkup.load(FOLDER.resolve("vaults.html"), FOLDER.resolve("vaults.css"));
        markup.rows("main", s -> rows);
        for (String action : List.of("exyliaplayervaults:open", "exyliaplayervaults:rename", "exyliaplayervaults:icon",
                "exyliaplayervaults:history", "exyliaplayervaults:clear", "exyliaplayervaults:buy", "exyliaplayervaults:list",
                "exyliaplayervaults:search")) {
            markup.action(action, (event, args) -> { });
        }
        assertEquals(List.of(), markup.problems(), name);
        Session session = new Session(markup.screen());
        session.state.putAll(values);
        List<String> problems = new ArrayList<>();
        List<Layout.Placed> placed = Layout.lay(markup.screen().render().apply(session), 480, 270);
        assertFalse(placed.isEmpty(), name);
        for (String word : expect) {
            assertTrue(placed.stream().anyMatch(b -> b.node().text() != null && b.node().text().toString().contains(word)),
                    name + " shows no \"" + word + "\"");
        }
        // The flat budget of the library: 400 displays; one text or one background is one.
        long displays = placed.stream().filter(b -> b.node().text() != null || b.node().background() != null || b.node().outline() != null).count();
        assertTrue(displays <= 400, name + " draws " + displays + " boxes");
        List<Layout.Placed> clickable = new ArrayList<>();
        for (Layout.Placed box : placed) {
            Node node = box.node();
            if (node.text() != null && node.wrap() <= 0 && (node.background() != null || node.outline() != null)) {
                double wanted = Math.max(node.height(), Layout.LINE * node.scale() + node.padTop() + node.padBottom());
                if (box.h() + 0.01 < wanted) problems.add(name + " cut " + box.key() + " " + box.h() + "/" + wanted);
            }
            if (box.x() >= 36 && box.y() >= 28 && node.text() != null && (box.y() + box.h() > 268 || box.x() + box.w() > 476)) {
                problems.add(name + " text past the canvas " + box.key() + " " + box.x() + "," + box.y() + " " + box.w() + "x" + box.h());
            }
            if (!node.pointable() || box.x() < 36) continue;
            clickable.add(box);
            if (box.x() < 4 || box.y() < 4 || box.x() + box.w() > 476 || box.y() + box.h() > 266) {
                problems.add(name + " outside " + box.key() + " " + box.x() + "," + box.y() + " " + box.w() + "x" + box.h());
            }
        }
        for (int i = 0; i < clickable.size(); i++) {
            for (int j = i + 1; j < clickable.size(); j++) {
                Layout.Placed a = clickable.get(i), b = clickable.get(j);
                boolean apart = a.x() + a.w() <= b.x() + 0.01 || b.x() + b.w() <= a.x() + 0.01
                        || a.y() + a.h() <= b.y() + 0.01 || b.y() + b.h() <= a.y() + 0.01;
                boolean nested = (a.x() <= b.x() && a.y() <= b.y() && a.x() + a.w() >= b.x() + b.w() && a.y() + a.h() >= b.y() + b.h())
                        || (b.x() <= a.x() && b.y() <= a.y() && b.x() + b.w() >= a.x() + a.w() && b.y() + b.h() >= a.y() + a.h());
                if (!apart && !nested) problems.add(name + " overlap " + a.key() + " / " + b.key());
            }
        }
        assertEquals(List.of(), problems.stream().distinct().toList());
    }

    private static Map<String, Object> with(Map<String, Object> v, Consumer<Map<String, Object>> change) {
        change.accept(v);
        return v;
    }

    @Test
    void own() throws Exception {
        check("own", base("list"), vaults(12, 27, false));
        check("own picked", with(base("list"), v -> put(v, "pick_vaults", "5")), vaults(12, 27, false));
        check("own picked full", with(base("list"), v -> put(v, "pick_vaults", "10")), vaults(12, 27, false), "Full");
        check("own picked empty", with(base("list"), v -> put(v, "pick_vaults", "7")), vaults(12, 27, false));
        check("buy picked", with(base("list"), v -> put(v, "pick_vaults", "13")), vaults(12, 27, false), "Hold", "$12,500,000");
        check("locked picked", with(base("list"), v -> put(v, "pick_vaults", "20")), vaults(12, 27, false), "Needs a higher rank");
        check("one", base("list"), vaults(1, 1, false));
        check("few", base("list"), vaults(3, 5, false));
    }

    @Test
    void none() throws Exception {
        check("none", base("list"), List.of());
    }

    @Test
    void staff() throws Exception {
        check("staff", with(base("list"), v -> put(v, "staff_view", "true")), vaults(27, 27, true));
        check("staff picked", with(base("list"), v -> put(v, "staff_view", "true", "pick_vaults", "9")), vaults(27, 27, true), "History", "Hold Empty");
    }

    @Test
    void search() throws Exception {
        check("search", base("search"), hits(14));
        check("search one", with(base("search"), v -> put(v, "search_hits", "1")), hits(1));
        check("search none", with(base("search"), v -> put(v, "search_hits", "0")), List.of());
    }

    static final class Session implements ScreenSession {
        final Map<String, Object> state = new HashMap<>();
        final Screen screen;

        Session(Screen screen) {
            this.screen = screen;
            state.putAll(screen.state());
        }

        @Override public Player viewer() { throw new UnsupportedOperationException(); }
        @Override public Screen screen() { return screen; }
        @Override @SuppressWarnings("unchecked") public <T> T state(String key, T fallback) {
            Object value = state.get(key);
            return value == null ? fallback : (T) value;
        }
        @Override public void set(String key, Object value) { if (value == null) state.remove(key); else state.put(key, value); }
        @Override public void redraw() { }
        @Override public boolean open() { return true; }
        @Override public void close() { }
    }
}
