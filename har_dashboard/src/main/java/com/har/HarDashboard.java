package com.har;

import java.awt.AlphaComposite;
import java.awt.BasicStroke;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GradientPaint;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Point;
import java.awt.RadialGradientPaint;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.awt.font.TextAttribute;
import java.awt.geom.Arc2D;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Line2D;
import java.awt.geom.Path2D;
import java.awt.geom.RoundRectangle2D;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.SwingUtilities;
import javax.swing.SwingWorker;
import javax.swing.Timer;
import javax.swing.plaf.basic.BasicScrollBarUI;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.JTableHeader;
import javax.swing.table.TableCellRenderer;

/**
 * Human Activity Recognition - Live Dashboard
 *
 * Features
 *  - Dark navy theme with activity-specific colours
 *  - Stat cards: current activity, confidence gauge, sensor status, totals
 *  - Activity analytics: donut distribution + estimated durations
 *  - Live monitoring: pulsing status, activity timeline, confidence trend
 *  - All DB work runs off the UI thread (SwingWorker) so the UI never freezes
 */
public class HarDashboard extends JFrame {

    // ------------------------------------------------------------------ DB
    private static final String URL = "jdbc:postgresql://localhost:5432/har_database";
    private static final String USER = "postgres";

    /** How many recent predictions feed the analytics widgets. */
    private static final int WINDOW = 600;
    /** How many bars the live timeline / trend shows. */
    private static final int TIMELINE = 90;
    /** Rows in the history table. */
    private static final int TABLE_ROWS = 15;
    /** Your Python script saves a prediction roughly every 1.65 s. */
    private static final double NOMINAL_STEP = 1.65;
    /** A gap larger than this between two records is treated as a pause. */
    private static final double GAP_CAP = NOMINAL_STEP * 4;

    private static final String WINDOW_SQL =
            "SELECT id, activity, confidence, recorded_at FROM ("
                    + " SELECT id, activity, confidence, recorded_at"
                    + " FROM activity_records ORDER BY id DESC LIMIT " + WINDOW
                    + ") t ORDER BY id ASC";

    private final Connection connection;
    private final AtomicBoolean busy = new AtomicBoolean(false);

    // --------------------------------------------------------------- Theme
    static final Color BG = new Color(0x0A0F1F);
    static final Color PANEL = new Color(0x111830);
    static final Color PANEL_2 = new Color(0x172042);
    static final Color BORDER = new Color(0x242F57);
    static final Color BORDER_LIGHT = new Color(0x34427A);
    static final Color TEXT = new Color(0xE9EDFF);
    static final Color MUTED = new Color(0x8792BF);
    static final Color ACCENT = new Color(0x5B8CFF);
    static final Color OK = new Color(0x22D3A5);
    static final Color WARN = new Color(0xF5A524);
    static final Color BAD = new Color(0xFF5C7A);

    private static final Color[] FALLBACK = {
            new Color(0x38BDF8), new Color(0xF472B6), new Color(0xA3E635),
            new Color(0xFB923C), new Color(0x2DD4BF), new Color(0xC084FC)
    };

    static Color colorFor(String activity) {
        if (activity == null) return MUTED;
        String a = activity.trim().toLowerCase();
        switch (a) {
            case "walking":  return new Color(0x22D3A5);
            case "standing": return new Color(0x5B8CFF);
            case "sitting":  return new Color(0xF5A524);
            case "laying":
            case "lying":    return new Color(0xB46BFF);
            case "running":  return new Color(0xFF5C7A);
            case "jogging":  return new Color(0xFF8A5C);
            default:
                return FALLBACK[Math.abs(a.hashCode()) % FALLBACK.length];
        }
    }

    // -------------------------------------------------------------- Widgets
    private HeroCard hero;
    private StatusPill statusPill;
    private DonutChart donut;
    private Card donutCard;
    private TimelineStrip timeline;
    private Sparkline sparkline;
    private DefaultTableModel tableModel;
    private JLabel footer;
    private final Timer pulseTimer;
    private final Timer refreshTimer;

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter FULL_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd  HH:mm:ss");

    // ===================================================================
    //  Construction
    // ===================================================================
    public HarDashboard(String password) throws SQLException {

        connection = DriverManager.getConnection(URL, USER, password);

        setTitle("Human Activity Recognition - Dashboard");
        setSize(1280, 940);
        setMinimumSize(new Dimension(1100, 820));
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setLocationRelativeTo(null);

        JPanel root = new JPanel(new BorderLayout(0, 18));
        root.setBackground(BG);
        root.setBorder(BorderFactory.createEmptyBorder(22, 28, 14, 28));
        setContentPane(root);

        root.add(buildHeader(), BorderLayout.NORTH);
        root.add(buildBody(), BorderLayout.CENTER);

        footer = new JLabel("Connecting...");
        footer.setFont(font(Font.PLAIN, 12));
        footer.setForeground(MUTED);
        root.add(footer, BorderLayout.SOUTH);

        // Pulse animation for the live dot
        pulseTimer = new Timer(40, e -> {
            statusPill.tick();
            hero.tick();
        });
        pulseTimer.start();

        // Data refresh
        triggerRefresh();
        refreshTimer = new Timer(2000, e -> triggerRefresh());
        refreshTimer.start();

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                pulseTimer.stop();
                refreshTimer.stop();
                try {
                    connection.close();
                } catch (SQLException ex) {
                    ex.printStackTrace();
                }
            }
        });
    }

    // ---------------------------------------------------------------- Header
    private JComponent buildHeader() {
        JPanel header = new JPanel(new BorderLayout(16, 0));
        header.setOpaque(false);

        header.add(new LogoMark(), BorderLayout.WEST);

        JPanel titles = new JPanel();
        titles.setOpaque(false);
        titles.setLayout(new BoxLayout(titles, BoxLayout.Y_AXIS));

        JLabel title = new JLabel("HUMAN ACTIVITY RECOGNITION");
        title.setFont(tracked(font(Font.BOLD, 22), 0.08f));
        title.setForeground(TEXT);

        JLabel sub = new JLabel("Real-time motion intelligence  \u00B7  PostgreSQL sensor stream");
        sub.setFont(font(Font.PLAIN, 12));
        sub.setForeground(MUTED);

        titles.add(Box.createVerticalGlue());
        titles.add(title);
        titles.add(Box.createVerticalStrut(2));
        titles.add(sub);
        titles.add(Box.createVerticalGlue());
        header.add(titles, BorderLayout.CENTER);

        statusPill = new StatusPill();
        JPanel right = new JPanel(new GridBagLayout());
        right.setOpaque(false);
        right.add(statusPill);
        header.add(right, BorderLayout.EAST);

        return header;
    }

    // ------------------------------------------------------------------ Body
    private JComponent buildBody() {
        JPanel body = new JPanel(new GridBagLayout());
        body.setOpaque(false);
        GridBagConstraints c = new GridBagConstraints();
        c.fill = GridBagConstraints.BOTH;
        c.gridx = 0;
        c.weightx = 1;

        // Row 1: hero - currently detected activity
        hero = new HeroCard();
        c.gridy = 0;
        c.weighty = 0;
        c.insets = new Insets(0, 0, 16, 0);
        body.add(hero, c);

        // Row 2: donut + timeline
        donut = new DonutChart();
        donutCard = new Card("ACTIVITY DISTRIBUTION", "last " + WINDOW + " predictions", donut);

        timeline = new TimelineStrip();
        sparkline = new Sparkline();
        JPanel live = new JPanel(new BorderLayout(0, 8));
        live.setOpaque(false);
        live.add(timeline, BorderLayout.NORTH);
        live.add(sparkline, BorderLayout.CENTER);
        Card timelineCard = new Card("LIVE ACTIVITY TIMELINE", "newest on the right", live);

        JPanel middle = new JPanel(new GridBagLayout());
        middle.setOpaque(false);
        GridBagConstraints m = new GridBagConstraints();
        m.fill = GridBagConstraints.BOTH;
        m.gridy = 0;
        m.weighty = 1;
        m.gridx = 0;
        m.weightx = 0.42;
        m.insets = new Insets(0, 0, 0, 8);
        middle.add(donutCard, m);
        m.gridx = 1;
        m.weightx = 0.58;
        m.insets = new Insets(0, 8, 0, 0);
        middle.add(timelineCard, m);

        c.gridy = 1;
        c.weighty = 0.45;
        c.insets = new Insets(0, 0, 16, 0);
        body.add(middle, c);

        // Row 3: history table
        c.gridy = 2;
        c.weighty = 0.55;
        c.insets = new Insets(0, 0, 0, 0);
        body.add(buildHistoryCard(), c);

        return body;
    }

    private Card buildHistoryCard() {
        String[] columns = {"ID", "ACTIVITY", "CONFIDENCE", "RECORDED AT"};
        tableModel = new DefaultTableModel(columns, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        JTable table = new JTable(tableModel);
        table.setOpaque(false);
        table.setShowGrid(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setRowHeight(34);
        table.setFocusable(false);
        table.setRowSelectionAllowed(false);
        table.setFillsViewportHeight(true);

        table.getColumnModel().getColumn(0).setCellRenderer(new CellRenderer(CellRenderer.ID));
        table.getColumnModel().getColumn(1).setCellRenderer(new CellRenderer(CellRenderer.ACTIVITY));
        table.getColumnModel().getColumn(2).setCellRenderer(new CellRenderer(CellRenderer.CONF));
        table.getColumnModel().getColumn(3).setCellRenderer(new CellRenderer(CellRenderer.TIME));
        table.getColumnModel().getColumn(0).setPreferredWidth(90);
        table.getColumnModel().getColumn(1).setPreferredWidth(240);
        table.getColumnModel().getColumn(2).setPreferredWidth(260);
        table.getColumnModel().getColumn(3).setPreferredWidth(300);

        JTableHeader th = table.getTableHeader();
        th.setReorderingAllowed(false);
        th.setResizingAllowed(false);
        th.setPreferredSize(new Dimension(0, 34));
        th.setDefaultRenderer(new HeaderRenderer());

        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.getVerticalScrollBar().setUI(new SlimScrollBarUI());
        scroll.getVerticalScrollBar().setPreferredSize(new Dimension(8, 0));
        scroll.getVerticalScrollBar().setOpaque(false);

        // Round the scroll area slightly by clipping through a wrapper
        JPanel wrap = new JPanel(new BorderLayout());
        wrap.setOpaque(false);
        wrap.setBorder(BorderFactory.createLineBorder(BORDER));
        wrap.add(scroll, BorderLayout.CENTER);

        return new Card("RECENT ACTIVITY HISTORY", "latest " + TABLE_ROWS + " records", wrap);
    }

    // ===================================================================
    //  Data loading (off the EDT)
    // ===================================================================
    private static class Rec {
        final long id;
        final String activity;
        final double confidence;
        final Timestamp at;

        Rec(long id, String activity, double confidence, Timestamp at) {
            this.id = id;
            this.activity = activity;
            this.confidence = confidence;
            this.at = at;
        }
    }

    private static class Snapshot {
        final List<Rec> records = new ArrayList<>();
        long total;
        final Map<String, Long> counts = new LinkedHashMap<>();
        final Map<String, Double> seconds = new LinkedHashMap<>();
    }

    private void triggerRefresh() {
        if (!busy.compareAndSet(false, true)) return; // previous refresh still running

        new SwingWorker<Snapshot, Void>() {
            @Override
            protected Snapshot doInBackground() throws Exception {
                return load();
            }

            @Override
            protected void done() {
                try {
                    apply(get());
                } catch (Exception ex) {
                    Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
                    footer.setForeground(BAD);
                    footer.setText("\u25CF Database error: " + cause.getMessage());
                    statusPill.set("OFFLINE", BAD, false);
                } finally {
                    busy.set(false);
                }
            }
        }.execute();
    }

    private Snapshot load() throws SQLException {
        Snapshot s = new Snapshot();

        try (Statement st = connection.createStatement()) {
            try (ResultSet rs = st.executeQuery("SELECT COUNT(*) FROM activity_records")) {
                if (rs.next()) s.total = rs.getLong(1);
            }
            try (ResultSet rs = st.executeQuery(WINDOW_SQL)) {
                while (rs.next()) {
                    double conf = rs.getDouble("confidence");
                    // Accept both 0-1 and 0-100 scales
                    if (conf > 0 && conf <= 1.0) conf *= 100.0;
                    s.records.add(new Rec(
                            rs.getLong("id"),
                            rs.getString("activity"),
                            conf,
                            rs.getTimestamp("recorded_at")));
                }
            }
        }

        // Count per activity
        Map<String, Long> raw = new LinkedHashMap<>();
        for (Rec r : s.records) raw.merge(key(r.activity), 1L, Long::sum);

        // Estimated wall-clock duration per activity. Because predictions overlap,
        // we use the time gaps between consecutive records instead of count * step.
        for (int i = 0; i < s.records.size() - 1; i++) {
            Rec a = s.records.get(i);
            Rec b = s.records.get(i + 1);
            if (a.at == null || b.at == null) continue;
            double dt = (b.at.getTime() - a.at.getTime()) / 1000.0;
            if (dt < 0) continue;
            if (dt > GAP_CAP) dt = NOMINAL_STEP; // pause in recording
            s.seconds.merge(key(a.activity), dt, Double::sum);
        }

        // Sort counts descending
        raw.entrySet().stream()
                .sorted((x, y) -> Long.compare(y.getValue(), x.getValue()))
                .forEach(e -> s.counts.put(e.getKey(), e.getValue()));

        return s;
    }

    // ===================================================================
    //  Apply data to widgets (on the EDT)
    // ===================================================================
    private void apply(Snapshot s) {
        List<Rec> recs = s.records;

        if (recs.isEmpty()) {
            hero.setWaiting();
            statusPill.set("NO DATA", WARN, false);
            footer.setForeground(MUTED);
            footer.setText("\u25CF Connected to PostgreSQL  \u00B7  table is empty");
            return;
        }

        Rec last = recs.get(recs.size() - 1);
        Color actColor = colorFor(last.activity);

        // ---- How long the current activity has been stable
        int i = recs.size() - 1;
        String lastKey = key(last.activity);
        while (i > 0 && key(recs.get(i - 1).activity).equals(lastKey)) i--;
        double stableSecs = 0;
        if (last.at != null && recs.get(i).at != null) {
            stableSecs = Math.max(0, (last.at.getTime() - recs.get(i).at.getTime()) / 1000.0);
        }

        // ---- Sensor status (age of the newest record)
        double age = last.at == null ? 0
                : Math.max(0, (System.currentTimeMillis() - last.at.getTime()) / 1000.0);
        String status;
        Color statusColor;
        if (age <= 6) {
            status = "LIVE";
            statusColor = OK;
        } else if (age <= 30) {
            status = "IDLE";
            statusColor = WARN;
        } else {
            status = "OFFLINE";
            statusColor = BAD;
        }
        statusPill.set(status, statusColor, status.equals("LIVE"));

        // ---- Hero card: always driven by the newest PostgreSQL record
        hero.set(last.activity, last.confidence, stableSecs, age, status, statusColor, s.total);

        // ---- Charts
        donut.setData(s.counts, s.seconds, recs.size());
        int from = Math.max(0, recs.size() - TIMELINE);
        List<Rec> tail = recs.subList(from, recs.size());
        timeline.setData(tail);
        sparkline.setData(tail);

        // ---- Table (newest first)
        tableModel.setRowCount(0);
        for (int k = recs.size() - 1, n = 0; k >= 0 && n < TABLE_ROWS; k--, n++) {
            Rec r = recs.get(k);
            tableModel.addRow(new Object[]{
                    r.id,
                    r.activity,
                    r.confidence,
                    r.at == null ? "--" : r.at.toLocalDateTime().format(FULL_FMT)
            });
        }

        footer.setForeground(MUTED);
        footer.setText("\u25CF Connected to PostgreSQL  \u00B7  live refresh every 2 s  \u00B7  analytics window: last "
                + recs.size() + " predictions");
    }

    // ===================================================================
    //  Helpers
    // ===================================================================
    static String key(String a) {
        return a == null ? "unknown" : a.trim().toLowerCase();
    }

    static String pretty(String a) {
        if (a == null) return "Unknown";
        a = a.trim().replace('_', ' ');
        if (a.isEmpty()) return "Unknown";
        return Character.toUpperCase(a.charAt(0)) + a.substring(1).toLowerCase();
    }

    static String fmtDuration(double secs) {
        long s = Math.round(secs);
        if (s < 60) return s + "s";
        long m = s / 60;
        long r = s % 60;
        if (m < 60) return m + "m " + String.format("%02d", r) + "s";
        return (m / 60) + "h " + String.format("%02d", m % 60) + "m";
    }

    static Color confColor(double pct) {
        if (pct >= 85) return OK;
        if (pct >= 60) return WARN;
        return BAD;
    }

    static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    static Font font(int style, float size) {
        return new Font("Segoe UI", style, (int) size).deriveFont(style, size);
    }

    static Font tracked(Font f, float tracking) {
        Map<TextAttribute, Object> attrs = new LinkedHashMap<>();
        attrs.put(TextAttribute.TRACKING, tracking);
        return f.deriveFont(attrs);
    }

    static Graphics2D aa(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    // ===================================================================
    //  Custom components
    // ===================================================================

    /** Rounded gradient card with a title row. */
    static class Card extends JPanel {
        private final JLabel subtitle = new JLabel();

        Card(String title, String sub, JComponent content) {
            super(new BorderLayout(0, 12));
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(16, 20, 18, 20));

            JPanel head = new JPanel(new BorderLayout());
            head.setOpaque(false);

            JLabel t = new JLabel(title);
            t.setFont(tracked(font(Font.BOLD, 12), 0.12f));
            t.setForeground(MUTED);
            head.add(t, BorderLayout.WEST);

            subtitle.setText(sub == null ? "" : sub);
            subtitle.setFont(font(Font.PLAIN, 11));
            subtitle.setForeground(alpha(MUTED, 190));
            head.add(subtitle, BorderLayout.EAST);

            add(head, BorderLayout.NORTH);
            add(content, BorderLayout.CENTER);
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, getWidth() - 1, getHeight() - 1, 22, 22);
            g2.setPaint(new GradientPaint(0, 0, PANEL_2, 0, getHeight(), PANEL));
            g2.fill(shape);
            g2.setColor(BORDER);
            g2.draw(shape);
            g2.dispose();
        }
    }

    /**
     * "Currently detected activity" hero card.
     *
     * Everything shown here (human figure, activity name, confidence %, bar and colour)
     * comes from the single newest prediction passed to set(), so they always agree.
     */
    static class HeroCard extends JComponent {
        /** Fixed card height - kept as the minimum too so the layout can never squash it. */
        private static final int CARD_H = 184;

        private String activity = null;
        private String name = "WAITING";
        private Color target = MUTED, shown = MUTED;
        private double confTarget = 0, confShown = 0;
        private double stable = 0, ageAtSet = 0;
        private long setAt = System.currentTimeMillis();
        private String status = "--";
        private Color statusColor = MUTED;
        private long total = 0;
        private boolean hasData = false;
        private double phase = 0;

        // Human figure state
        private String figKey = null;     // activity whose pose is currently drawn
        private double walkPhase = 0;     // advances only while the pose is "walking"
        private double appear = 1;        // 0..1 fade/scale-in when the pose changes
        HeroCard() {
            setOpaque(false);
            setPreferredSize(new Dimension(200, CARD_H));
            setMinimumSize(new Dimension(200, CARD_H));
        }

        void set(String activity, double conf, double stable, double age,
                 String status, Color statusColor, long total) {
            this.activity = activity;
            this.name = pretty(activity).toUpperCase();
            this.target = colorFor(activity);
            this.confTarget = conf;
            this.stable = stable;
            this.ageAtSet = age;
            this.setAt = System.currentTimeMillis();
            this.status = status;
            this.statusColor = statusColor;
            this.total = total;
            this.hasData = true;

            // New prediction -> pick the matching pose. Fade it in if the pose changed.
            String nk = key(activity);
            if (figKey != null && !nk.equals(figKey)) appear = 0.25;
            figKey = nk;
            repaint();
        }

        void setWaiting() {
            hasData = false;
            name = "WAITING";
            activity = null;
            figKey = null;
            target = MUTED;
            status = "NO DATA";
            statusColor = WARN;
            repaint();
        }

        /** Called by the animation timer: eases colour / bar, pulses and animates the figure. */
        void tick() {
            phase += 0.07;
            if ("walking".equals(figKey)) walkPhase += 0.2;      // looping gait cycle
            if (appear < 1) appear = Math.min(1, appear + 0.12); // pose change fade-in
            int r = (int) (shown.getRed() + (target.getRed() - shown.getRed()) * 0.12);
            int gr = (int) (shown.getGreen() + (target.getGreen() - shown.getGreen()) * 0.12);
            int b = (int) (shown.getBlue() + (target.getBlue() - shown.getBlue()) * 0.12);
            // make sure we actually converge
            if (Math.abs(target.getRed() - r) < 2) r = target.getRed();
            if (Math.abs(target.getGreen() - gr) < 2) gr = target.getGreen();
            if (Math.abs(target.getBlue() - b) < 2) b = target.getBlue();
            shown = new Color(r, gr, b);
            confShown += (confTarget - confShown) * 0.12;
            if (Math.abs(confTarget - confShown) < 0.005) confShown = confTarget;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            boolean live = hasData && "LIVE".equals(status);

            int figCx = (int) (w * 0.36);          // figure column centre
            int divX = w / 2;                      // divider
            int textX = divX + 56;                 // text column start
            int barRight = w - Math.max(64, (int) (w * 0.07));

            // ---- Background
            RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 28, 28);
            g2.setPaint(new GradientPaint(0, 0, PANEL_2, 0, h, PANEL));
            g2.fill(shape);
            Shape old = g2.getClip();
            g2.clip(shape);
            g2.setPaint(new RadialGradientPaint(new Point(figCx, h / 2), w * 0.45f,
                    new float[]{0f, 1f}, new Color[]{alpha(shown, 60), alpha(shown, 0)}));
            g2.fillRect(0, 0, w, h);
            g2.setClip(old);
            g2.setStroke(new BasicStroke(1.5f));
            g2.setColor(alpha(shown, 95));
            g2.draw(shape);

            // ---- Heading (centred) with the live dot
            String head = "CURRENTLY DETECTED ACTIVITY";
            g2.setFont(tracked(font(Font.BOLD, 12), 0.16f));
            FontMetrics hfm = g2.getFontMetrics();
            int headY = 32;
            int hx = (w - hfm.stringWidth(head) - 18) / 2;
            g2.setColor(live ? shown : statusColor);
            g2.fillOval(hx, headY - 9, 9, 9);
            g2.setColor(MUTED);
            g2.drawString(head, hx + 18, headY);

            // ---- Figure medallion
            int D = Math.min(118, h - 66);
            int medY = 54 + Math.max(0, (h - 66 - D) / 2);
            int medX = figCx - D / 2;
            double t = (Math.sin(phase) + 1) / 2.0;
            if (live) {
                int grow = (int) (5 + 10 * t);
                g2.setStroke(new BasicStroke(2f));
                g2.setColor(alpha(shown, (int) (90 * (1 - t))));
                g2.drawOval(medX - grow, medY - grow, D + grow * 2, D + grow * 2);
            }
            g2.setColor(alpha(shown, 34));
            g2.fillOval(medX, medY, D, D);
            g2.setStroke(new BasicStroke(1.5f));
            g2.setColor(alpha(shown, 120));
            g2.drawOval(medX, medY, D, D);
            drawFigure(g2, activity == null ? "" : key(activity),
                    figCx, medY + D / 2.0, shown, walkPhase, appear);

            // ---- Divider
            g2.setStroke(new BasicStroke(1f));
            g2.setColor(new Color(255, 255, 255, 26));
            g2.drawLine(divX, 52, divX, h - 24);

            // ---- Big activity name (shrinks to fit)
            int avail = barRight - textX;
            float size = 48f;
            Font nf = tracked(font(Font.BOLD, size), 0.03f);
            FontMetrics fm = g2.getFontMetrics(nf);
            while (fm.stringWidth(name) > avail && size > 26f) {
                size -= 2f;
                nf = tracked(font(Font.BOLD, size), 0.03f);
                fm = g2.getFontMetrics(nf);
            }
            g2.setFont(nf);
            int ny = 90;
            g2.setColor(shown);
            g2.drawString(name, textX, ny);

            // ---- Confidence % + label
            String pct = hasData ? String.format("%.2f%%", confShown) : "--";
            int cy = ny + 36;
            g2.setFont(font(Font.BOLD, 30));
            fm = g2.getFontMetrics();
            g2.setColor(TEXT);
            g2.drawString(pct, textX, cy);
            g2.setFont(font(Font.PLAIN, 13));
            g2.setColor(MUTED);
            g2.drawString("Prediction confidence", textX + fm.stringWidth(pct) + 16, cy);

            // ---- Horizontal confidence bar
            int by = cy + 12, bh = 10, bw = Math.max(40, barRight - textX);
            g2.setColor(new Color(255, 255, 255, 22));
            g2.fillRoundRect(textX, by, bw, bh, bh, bh);
            if (hasData) {
                double v = Math.max(0, Math.min(100, confShown));
                int fw = (int) Math.round(bw * v / 100.0);
                g2.setColor(shown);
                g2.fillRoundRect(textX, by, Math.max(fw, bh), bh, bh, bh);
            }

            // ---- Sub line
            String sub;
            if (hasData) {
                double age = ageAtSet + (System.currentTimeMillis() - setAt) / 1000.0;
                String upd = age < 3 ? "Updated just now" : "Updated " + fmtDuration(age) + " ago";
                sub = "Stable for " + fmtDuration(stable) + "   \u00B7   " + upd;
            } else {
                sub = "Waiting for the first prediction...";
            }
            g2.setFont(font(Font.PLAIN, 12));
            g2.setColor(MUTED);
            g2.drawString(sub, textX, by + bh + 20);

            g2.dispose();
        }

        // -------------------------------------------------------------
        //  Human figure (pure Java2D vector drawing, no external assets)
        // -------------------------------------------------------------

        /** Draws the pose for the given activity key, centred on (cx, cy). */
        private static void drawFigure(Graphics2D g, String key, double cx, double cy,
                                       Color c, double walkPhase, double appear) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.translate(cx, cy);
            double sc = (0.9 + 0.1 * appear) * 1.15;
            g2.scale(sc, sc);
            g2.setComposite(AlphaComposite.SrcOver.derive((float) Math.max(0, Math.min(1, appear))));
            g2.setColor(c);

            switch (key) {
                case "standing":
                    drawStanding(g2, c);
                    break;
                case "walking":
                    drawWalking(g2, c, walkPhase);
                    break;
                case "sitting":
                    drawSitting(g2, c);
                    break;
                default:
                    drawOther(g2, key, c);
            }
            g2.dispose();
        }

        private static BasicStroke rnd(float w) {
            return new BasicStroke(w, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND);
        }

        private static void shadow(Graphics2D g2, double y, double rx, double ry, Color c) {
            g2.setColor(alpha(c, 42));
            g2.fill(new Ellipse2D.Double(-rx, y - ry, rx * 2, ry * 2));
        }

        /** Upright, front view: straight legs, arms hanging naturally. */
        private static void drawStanding(Graphics2D g2, Color c) {
            shadow(g2, 46, 24, 3.5, c);
            g2.setColor(c);

            // legs + feet
            for (int s = -1; s <= 1; s += 2) {
                g2.setStroke(rnd(8.5f));
                Path2D leg = new Path2D.Double();
                leg.moveTo(s * 4.5, 4);
                leg.lineTo(s * 5.5, 24);
                leg.lineTo(s * 6.2, 43);
                g2.draw(leg);
                g2.setStroke(rnd(5f));
                g2.draw(new Line2D.Double(s * 6.2, 45, s * 12, 45));
            }

            // torso (rounded trapezoid)
            Path2D torso = new Path2D.Double();
            torso.moveTo(-12, -20);
            torso.lineTo(12, -20);
            torso.lineTo(8.5, 5);
            torso.lineTo(-8.5, 5);
            torso.closePath();
            g2.fill(torso);
            g2.setStroke(rnd(5f));
            g2.draw(torso);

            // arms
            g2.setStroke(rnd(6.5f));
            for (int s = -1; s <= 1; s += 2) {
                Path2D arm = new Path2D.Double();
                arm.moveTo(s * 15.5, -18);
                arm.lineTo(s * 19, -3);
                arm.lineTo(s * 19.5, 11);
                g2.draw(arm);
            }

            // neck + head
            g2.setStroke(rnd(6f));
            g2.draw(new Line2D.Double(0, -25, 0, -19));
            g2.fill(new Ellipse2D.Double(-10.5, -44.5, 21, 21));
        }

        /** {kneeX, kneeY, footX, footY} of a two-segment limb. Angles from straight down, + = forward. */
        private static double[] chain(double x, double y, double a1, double l1, double a2, double l2) {
            double kx = x + l1 * Math.sin(a1), ky = y + l1 * Math.cos(a1);
            return new double[]{kx, ky, kx + l2 * Math.sin(a2), ky + l2 * Math.cos(a2)};
        }

        private static void poly(Graphics2D g2, double x, double y, double[] r) {
            Path2D p = new Path2D.Double();
            p.moveTo(x, y);
            p.lineTo(r[0], r[1]);
            p.lineTo(r[2], r[3]);
            g2.draw(p);
        }

        /**
         * Side view walking cycle driven by wp (radians). One leg swings forward while the other
         * goes back, the knee bends on the swing, and the arms swing opposite to the legs.
         */
        private static void drawWalking(Graphics2D g2, Color c, double wp) {
            // floor line with dashes that slide backwards so the figure feels like it is walking
            g2.setColor(alpha(c, 40));
            g2.setStroke(rnd(2f));
            g2.draw(new Line2D.Double(-36, 47, 36, 47));
            g2.setColor(alpha(c, 90));
            double off = (wp * 10) % 22;
            for (int k = -2; k <= 3; k++) {
                double x = k * 22 - off;
                if (x > -34 && x + 8 < 34) g2.draw(new Line2D.Double(x, 47, x + 8, 47));
            }

            double thigh = 20, shin = 20;
            double[] ph = {wp, wp + Math.PI};          // near leg, far leg
            double[][] leg = new double[2][];
            double maxFoot = 0;
            for (int i = 0; i < 2; i++) {
                double s = Math.sin(ph[i]), co = Math.cos(ph[i]);
                double a1 = Math.toRadians(27) * s;                          // thigh swing
                double flex = Math.toRadians(4 + 40 * Math.max(0, co));      // knee bends while swinging forward
                leg[i] = chain(0, 0, a1, thigh, a1 - flex, shin);
                maxFoot = Math.max(maxFoot, leg[i][3]);
            }
            double hipY = 44 - maxFoot;                // keeps the lower foot on the floor (natural bob)
            g2.translate(0, hipY);

            // arms swing opposite to the leg on the same side
            double[][] armPts = new double[2][];
            for (int i = 0; i < 2; i++) {
                double a1 = -Math.toRadians(30) * Math.sin(ph[i]);
                double fore = a1 + Math.toRadians(20 + 18 * Math.max(0, a1 / Math.toRadians(30)));
                armPts[i] = chain(2, -22, a1, 13, fore, 12);
            }

            Color far = alpha(c, 125);

            // far side first (behind the torso)
            g2.setColor(far);
            g2.setStroke(rnd(8.5f));
            poly(g2, 0, 0, leg[1]);
            g2.setStroke(rnd(5f));
            g2.draw(new Line2D.Double(leg[1][2], leg[1][3], leg[1][2] + 7, leg[1][3]));
            g2.setStroke(rnd(6.5f));
            poly(g2, 2, -22, armPts[1]);

            // torso + head
            g2.setColor(c);
            g2.setStroke(rnd(14f));
            g2.draw(new Line2D.Double(0, 0, 2, -22));
            g2.setStroke(rnd(6f));
            g2.draw(new Line2D.Double(2.5, -29, 3, -25));
            g2.fill(new Ellipse2D.Double(3.5 - 10.5, -38 - 10.5, 21, 21));

            // near side on top
            g2.setStroke(rnd(8.5f));
            poly(g2, 0, 0, leg[0]);
            g2.setStroke(rnd(5f));
            g2.draw(new Line2D.Double(leg[0][2], leg[0][3], leg[0][2] + 7, leg[0][3]));
            g2.setStroke(rnd(6.5f));
            poly(g2, 2, -22, armPts[0]);
        }

        /** Side view seated on a chair: bent hips and knees, hands resting on the thighs. */
        private static void drawSitting(Graphics2D g2, Color c) {
            g2.translate(0, -6);
            Color dim = alpha(c, 105);

            // floor
            g2.setColor(alpha(c, 40));
            g2.setStroke(rnd(2f));
            g2.draw(new Line2D.Double(-36, 46, 36, 46));

            // chair: seat, back and legs
            g2.setColor(dim);
            g2.setStroke(rnd(4.5f));
            g2.draw(new Line2D.Double(-22, 24, -22, -6));    // backrest
            g2.draw(new Line2D.Double(-19, 26, -19, 45));     // back leg
            g2.draw(new Line2D.Double(12, 26, 12, 45));       // front leg
            g2.setStroke(rnd(5f));
            g2.draw(new Line2D.Double(-22, 24, 14, 24));      // seat

            // far leg (behind)
            g2.setColor(alpha(c, 130));
            g2.setStroke(rnd(8.5f));
            Path2D far = new Path2D.Double();
            far.moveTo(-10, 18);
            far.lineTo(17, 19);
            far.lineTo(18, 42);
            g2.draw(far);
            g2.setStroke(rnd(5f));
            g2.draw(new Line2D.Double(18, 43, 25, 43));

            // torso + head
            g2.setColor(c);
            g2.setStroke(rnd(13f));
            g2.draw(new Line2D.Double(-11, 17, -11, -7));
            g2.fill(new Ellipse2D.Double(-9 - 10.5, -21 - 10.5, 21, 21));

            // near leg
            g2.setStroke(rnd(8.5f));
            Path2D near = new Path2D.Double();
            near.moveTo(-11, 18);
            near.lineTo(13, 18.5);
            near.lineTo(14, 41);
            g2.draw(near);
            g2.setStroke(rnd(5f));
            g2.draw(new Line2D.Double(14, 43, 22, 43));

            // arm resting on the thigh
            g2.setStroke(rnd(6.5f));
            Path2D arm = new Path2D.Double();
            arm.moveTo(-9, -4);
            arm.lineTo(-4, 9);
            arm.lineTo(9, 11);
            g2.draw(arm);
        }

        /** Pictograms for any other activity the model might report (kept from the previous version). */
        private static void drawOther(Graphics2D g2, String key, Color c) {
            g2.setStroke(new BasicStroke(5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));

            switch (key) {
                case "running":
                case "jogging":
                    head(g2, 11, -30);
                    line(g2, 7, -20, -3, 8);
                    line(g2, 5, -14, -12, -6);
                    line(g2, 5, -14, 19, -10);
                    line(g2, -3, 8, -20, 28);
                    line(g2, -3, 8, 14, 20);
                    line(g2, 14, 20, 10, 38);
                    break;
                case "laying":
                case "lying":
                    head(g2, -32, 4);
                    line(g2, -22, 4, 14, 4);
                    line(g2, 14, 4, 34, 4);
                    line(g2, -14, 4, -4, -8);
                    g2.setColor(alpha(c, 110));
                    line(g2, -42, 20, 42, 20);
                    break;
                default: {
                    Path2D wave = new Path2D.Double();
                    wave.moveTo(-36, 0);
                    wave.lineTo(-20, 0);
                    wave.lineTo(-10, -26);
                    wave.lineTo(6, 28);
                    wave.lineTo(16, 0);
                    wave.lineTo(36, 0);
                    g2.draw(wave);
                }
            }
        }

        private static void head(Graphics2D g2, double x, double y) {
            g2.fill(new Ellipse2D.Double(x - 8.5, y - 8.5, 17, 17));
        }

        private static void line(Graphics2D g2, double x1, double y1, double x2, double y2) {
            g2.draw(new Line2D.Double(x1, y1, x2, y2));
        }
    }

    /** Big-number KPI card. */
    static class StatCard extends JComponent {
        private final String title;
        private String value = "--";
        private String sub = "";
        private Color accent = ACCENT;
        private double progress = -1;

        StatCard(String title) {
            this.title = title;
            setOpaque(false);
            setPreferredSize(new Dimension(200, 132));
        }

        void set(String value, Color accent, String sub, double progress) {
            this.value = value;
            this.accent = accent;
            this.sub = sub;
            this.progress = progress;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            RoundRectangle2D shape = new RoundRectangle2D.Float(0.5f, 0.5f, w - 1, h - 1, 22, 22);

            g2.setPaint(new GradientPaint(0, 0, PANEL_2, 0, h, PANEL));
            g2.fill(shape);

            // Soft accent glow in the top-right corner
            Shape oldClip = g2.getClip();
            g2.clip(shape);
            g2.setPaint(new RadialGradientPaint(new Point(w - 10, 0), w * 0.55f,
                    new float[]{0f, 1f}, new Color[]{alpha(accent, 70), alpha(accent, 0)}));
            g2.fillRect(0, 0, w, h);
            g2.setClip(oldClip);

            g2.setColor(BORDER);
            g2.draw(shape);

            // Accent tab
            g2.setColor(accent);
            g2.fillRoundRect(0, 22, 4, 26, 4, 4);

            // Title
            g2.setFont(tracked(font(Font.BOLD, 11), 0.14f));
            g2.setColor(MUTED);
            g2.drawString(title, 22, 34);

            // Value (shrink to fit)
            float size = 32f;
            Font vf = font(Font.BOLD, size);
            FontMetrics fm = g2.getFontMetrics(vf);
            while (fm.stringWidth(value) > w - 44 && size > 16f) {
                size -= 1f;
                vf = font(Font.BOLD, size);
                fm = g2.getFontMetrics(vf);
            }
            g2.setFont(vf);
            g2.setColor(accent);
            g2.drawString(value, 22, 78);

            // Sub text
            g2.setFont(font(Font.PLAIN, 12));
            g2.setColor(MUTED);
            String s = sub;
            FontMetrics sfm = g2.getFontMetrics();
            while (sfm.stringWidth(s) > w - 44 && s.length() > 4) s = s.substring(0, s.length() - 2);
            g2.drawString(s, 22, 100);

            // Progress bar
            if (progress >= 0) {
                int bx = 22, by = h - 20, bw = w - 44, bh = 6;
                g2.setColor(new Color(255, 255, 255, 22));
                g2.fillRoundRect(bx, by, bw, bh, bh, bh);
                int fw = (int) Math.round(bw * Math.max(0, Math.min(1, progress)));
                g2.setPaint(new GradientPaint(bx, 0, alpha(accent, 140), bx + bw, 0, accent));
                g2.fillRoundRect(bx, by, Math.max(fw, bh), bh, bh, bh);
            }
            g2.dispose();
        }
    }

    /** Header pill with a pulsing dot. */
    static class StatusPill extends JComponent {
        private String text = "CONNECTING";
        private Color color = MUTED;
        private boolean pulse = false;
        private double phase = 0;

        StatusPill() {
            setPreferredSize(new Dimension(150, 38));
            setOpaque(false);
        }

        void set(String text, Color color, boolean pulse) {
            this.text = text;
            this.color = color;
            this.pulse = pulse;
            repaint();
        }

        void tick() {
            phase += 0.07;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            g2.setColor(alpha(color, 30));
            g2.fillRoundRect(0, 0, w - 1, h - 1, h, h);
            g2.setColor(alpha(color, 120));
            g2.drawRoundRect(0, 0, w - 1, h - 1, h, h);

            int cx = 22, cy = h / 2;
            if (pulse) {
                double t = (Math.sin(phase) + 1) / 2.0;
                int r = (int) (5 + 7 * t);
                g2.setColor(alpha(color, (int) (110 * (1 - t))));
                g2.fillOval(cx - r, cy - r, r * 2, r * 2);
            }
            g2.setColor(color);
            g2.fillOval(cx - 5, cy - 5, 10, 10);

            g2.setFont(tracked(font(Font.BOLD, 12), 0.14f));
            g2.setColor(color);
            g2.drawString(text, 40, cy + 4);
            g2.dispose();
        }
    }

    /** Small gradient logo with a pulse wave. */
    static class LogoMark extends JComponent {
        LogoMark() {
            setPreferredSize(new Dimension(48, 48));
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int s = Math.min(getWidth(), getHeight());
            g2.setPaint(new GradientPaint(0, 0, new Color(0x5B8CFF), s, s, new Color(0x9A5BFF)));
            g2.fillRoundRect(0, 0, s, s, 16, 16);

            Path2D wave = new Path2D.Double();
            wave.moveTo(9, 25);
            wave.lineTo(17, 25);
            wave.lineTo(21, 13);
            wave.lineTo(27, 37);
            wave.lineTo(31, 25);
            wave.lineTo(39, 25);
            g2.setColor(Color.WHITE);
            g2.setStroke(new BasicStroke(2.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(wave);
            g2.dispose();
        }
    }

    /** Donut chart + legend with counts and estimated durations. */
    static class DonutChart extends JComponent {
        private Map<String, Long> counts = new LinkedHashMap<>();
        private Map<String, Double> seconds = new LinkedHashMap<>();
        private int total = 0;

        DonutChart() {
            setOpaque(false);
            setPreferredSize(new Dimension(300, 200));
        }

        void setData(Map<String, Long> counts, Map<String, Double> seconds, int total) {
            this.counts = counts;
            this.seconds = seconds;
            this.total = total;
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            int size = Math.max(80, Math.min(h - 6, (int) (w * 0.46)));
            int cx = 0, cy = (h - size) / 2;
            float stroke = size * 0.15f;

            Rectangle2D_ ring = new Rectangle2D_(cx + stroke / 2, cy + stroke / 2, size - stroke, size - stroke);

            // Track
            g2.setStroke(new BasicStroke(stroke, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
            g2.setColor(new Color(255, 255, 255, 14));
            g2.draw(new Arc2D.Double(ring.x, ring.y, ring.w, ring.h, 0, 360, Arc2D.OPEN));

            if (total > 0 && !counts.isEmpty()) {
                double start = 90;
                boolean multi = counts.size() > 1;
                for (Map.Entry<String, Long> e : counts.entrySet()) {
                    double extent = -360.0 * e.getValue() / total;
                    double draw = extent;
                    if (multi && Math.abs(extent) > 5) draw = extent + 2.5; // small gap
                    g2.setColor(colorFor(e.getKey()));
                    g2.draw(new Arc2D.Double(ring.x, ring.y, ring.w, ring.h, start, draw, Arc2D.OPEN));
                    start += extent;
                }
            }

            // Centre label
            String big = String.valueOf(total);
            g2.setFont(font(Font.BOLD, size * 0.2f));
            FontMetrics fm = g2.getFontMetrics();
            g2.setColor(TEXT);
            g2.drawString(big, cx + (size - fm.stringWidth(big)) / 2f, cy + size / 2f + fm.getAscent() * 0.2f);
            g2.setFont(font(Font.PLAIN, 11));
            fm = g2.getFontMetrics();
            g2.setColor(MUTED);
            String small = "predictions";
            g2.drawString(small, cx + (size - fm.stringWidth(small)) / 2f, cy + size / 2f + 20 + fm.getAscent() * 0.2f);

            // Legend
            int lx = size + 28;
            int rows = Math.min(counts.size(), 5);
            int rowH = Math.min(46, Math.max(34, (h - 8) / Math.max(rows, 1)));
            int ly = (h - rows * rowH) / 2;
            int i = 0;
            for (Map.Entry<String, Long> e : counts.entrySet()) {
                if (i >= rows) break;
                int y = ly + i * rowH;
                Color c = colorFor(e.getKey());

                g2.setColor(c);
                g2.fillRoundRect(lx, y + 6, 10, 10, 4, 4);

                g2.setFont(font(Font.BOLD, 14));
                g2.setColor(TEXT);
                g2.drawString(pretty(e.getKey()), lx + 20, y + 16);

                String pct = Math.round(100.0 * e.getValue() / Math.max(total, 1)) + "%";
                g2.setFont(font(Font.BOLD, 14));
                g2.setColor(c);
                FontMetrics pfm = g2.getFontMetrics();
                g2.drawString(pct, w - pfm.stringWidth(pct) - 2, y + 16);

                double secs = seconds.getOrDefault(e.getKey(), 0.0);
                g2.setFont(font(Font.PLAIN, 12));
                g2.setColor(MUTED);
                g2.drawString(e.getValue() + " preds  \u00B7  ~" + fmtDuration(secs), lx + 20, y + 33);
                i++;
            }
            if (counts.isEmpty()) {
                g2.setFont(font(Font.PLAIN, 13));
                g2.setColor(MUTED);
                g2.drawString("Waiting for data...", lx, h / 2);
            }
            g2.dispose();
        }

        /** Tiny helper so we can pass doubles to Arc2D without clutter. */
        private static class Rectangle2D_ {
            final double x, y, w, h;

            Rectangle2D_(double x, double y, double w, double h) {
                this.x = x;
                this.y = y;
                this.w = w;
                this.h = h;
            }
        }
    }

    /** Coloured bar timeline: one bar per prediction, opacity = confidence. */
    static class TimelineStrip extends JComponent {
        private List<Rec> data = new ArrayList<>();

        TimelineStrip() {
            setOpaque(false);
            setPreferredSize(new Dimension(300, 78));
        }

        void setData(List<Rec> d) {
            this.data = new ArrayList<>(d);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            int barAreaH = h - 22;
            int n = data.size();

            if (n == 0) {
                g2.setFont(font(Font.PLAIN, 13));
                g2.setColor(MUTED);
                g2.drawString("Waiting for data...", 0, barAreaH / 2);
                g2.dispose();
                return;
            }

            float gap = 2f;
            float barW = Math.max(2f, (w - gap * (n - 1)) / n);
            for (int i = 0; i < n; i++) {
                Rec r = data.get(i);
                Color c = colorFor(r.activity);
                int a = (int) (95 + 160 * Math.max(0, Math.min(1, r.confidence / 100.0)));
                float x = i * (barW + gap);
                g2.setColor(alpha(c, a));
                g2.fill(new RoundRectangle2D.Float(x, 0, barW, barAreaH, 5, 5));
            }
            // Highlight the newest bar
            float lx = (n - 1) * (barW + gap);
            g2.setColor(alpha(Color.WHITE, 200));
            g2.setStroke(new BasicStroke(1.4f));
            g2.draw(new RoundRectangle2D.Float(lx, 0.5f, barW, barAreaH - 1, 5, 5));

            g2.setFont(tracked(font(Font.BOLD, 10), 0.12f));
            g2.setColor(MUTED);
            g2.drawString("OLDER", 0, h - 4);
            FontMetrics fm = g2.getFontMetrics();
            g2.drawString("NOW", w - fm.stringWidth("NOW"), h - 4);
            g2.dispose();
        }
    }

    /** Confidence trend line with gradient fill. */
    static class Sparkline extends JComponent {
        private List<Rec> data = new ArrayList<>();

        Sparkline() {
            setOpaque(false);
            setPreferredSize(new Dimension(300, 120));
        }

        void setData(List<Rec> d) {
            this.data = new ArrayList<>(d);
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();

            g2.setFont(tracked(font(Font.BOLD, 10), 0.12f));
            g2.setColor(MUTED);
            g2.drawString("CONFIDENCE TREND", 0, 12);

            int n = data.size();
            if (n < 2) {
                g2.dispose();
                return;
            }

            int left = 34, right = 6, top = 24, bottom = 6;
            int pw = w - left - right, ph = h - top - bottom;
            if (pw <= 0 || ph <= 0) {
                g2.dispose();
                return;
            }

            double min = 100;
            for (Rec r : data) min = Math.min(min, r.confidence);
            double lo = Math.max(0, Math.floor((min - 5) / 10.0) * 10.0);
            double hi = 100;
            if (hi - lo < 20) lo = Math.max(0, hi - 20);

            // Grid + labels
            g2.setFont(font(Font.PLAIN, 10));
            for (int k = 0; k <= 2; k++) {
                double v = lo + (hi - lo) * k / 2.0;
                int y = top + (int) (ph * (1 - k / 2.0));
                g2.setColor(new Color(255, 255, 255, 18));
                g2.drawLine(left, y, left + pw, y);
                g2.setColor(MUTED);
                g2.drawString((int) Math.round(v) + "%", 0, y + 4);
            }

            // Build path
            double[] xs = new double[n];
            double[] ys = new double[n];
            for (int i = 0; i < n; i++) {
                xs[i] = left + pw * (i / (double) (n - 1));
                double v = Math.max(lo, Math.min(hi, data.get(i).confidence));
                ys[i] = top + ph * (1 - (v - lo) / (hi - lo));
            }
            Path2D line = new Path2D.Double();
            line.moveTo(xs[0], ys[0]);
            for (int i = 1; i < n; i++) line.lineTo(xs[i], ys[i]);

            Path2D area = new Path2D.Double(line);
            area.lineTo(xs[n - 1], top + ph);
            area.lineTo(xs[0], top + ph);
            area.closePath();

            g2.setPaint(new GradientPaint(0, top, alpha(ACCENT, 110), 0, top + ph, alpha(ACCENT, 0)));
            g2.fill(area);

            g2.setColor(ACCENT);
            g2.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g2.draw(line);

            // Latest point
            Color dot = colorFor(data.get(n - 1).activity);
            g2.setColor(alpha(dot, 70));
            g2.fillOval((int) xs[n - 1] - 8, (int) ys[n - 1] - 8, 16, 16);
            g2.setColor(dot);
            g2.fillOval((int) xs[n - 1] - 4, (int) ys[n - 1] - 4, 8, 8);
            g2.dispose();
        }
    }

    // ===================================================================
    //  Table rendering
    // ===================================================================
    static class HeaderRenderer implements TableCellRenderer {
        @Override
        public java.awt.Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            JLabel l = new JLabel(String.valueOf(value));
            l.setOpaque(true);
            l.setBackground(new Color(0x0D1329));
            l.setForeground(MUTED);
            l.setFont(tracked(font(Font.BOLD, 11), 0.12f));
            l.setBorder(BorderFactory.createCompoundBorder(
                    BorderFactory.createMatteBorder(0, 0, 1, 0, BORDER),
                    BorderFactory.createEmptyBorder(0, 16, 0, 12)));
            return l;
        }
    }

    static class CellRenderer extends DefaultTableCellRenderer {
        static final int ID = 0, ACTIVITY = 1, CONF = 2, TIME = 3;
        private final int kind;
        private int row;
        private Object val;

        CellRenderer(int kind) {
            this.kind = kind;
        }

        @Override
        public java.awt.Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            super.getTableCellRendererComponent(table,
                    (kind == ID || kind == TIME) ? value : "", false, false, row, column);
            this.row = row;
            this.val = value;
            setOpaque(false);
            setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 12));
            setForeground(kind == ID ? MUTED : (kind == TIME ? TEXT : TEXT));
            setFont(font(Font.PLAIN, 13));
            return this;
        }

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = aa(g);
            int w = getWidth(), h = getHeight();
            if (row % 2 == 1) {
                g2.setColor(new Color(255, 255, 255, 8));
                g2.fillRect(0, 0, w, h);
            }

            if (kind == ACTIVITY) {
                String name = pretty(val == null ? null : val.toString());
                Color c = colorFor(val == null ? null : val.toString());
                g2.setFont(font(Font.BOLD, 12));
                FontMetrics fm = g2.getFontMetrics();
                int pw = fm.stringWidth(name) + 36, ph = 24;
                int x = 16, y = (h - ph) / 2;
                g2.setColor(alpha(c, 38));
                g2.fillRoundRect(x, y, pw, ph, ph, ph);
                g2.setColor(alpha(c, 120));
                g2.drawRoundRect(x, y, pw, ph, ph, ph);
                g2.setColor(c);
                g2.fillOval(x + 10, y + ph / 2 - 3, 6, 6);
                g2.drawString(name, x + 22, y + ph / 2 + fm.getAscent() / 2 - 1);
                g2.dispose();
                return;
            }

            if (kind == CONF) {
                double v = val instanceof Number ? ((Number) val).doubleValue() : 0;
                if (v > 0 && v <= 1.0) v *= 100.0;
                Color c = confColor(v);
                int bx = 16, bw = 120, bh = 6, by = (h - bh) / 2;
                g2.setColor(new Color(255, 255, 255, 22));
                g2.fillRoundRect(bx, by, bw, bh, bh, bh);
                int fw = (int) Math.round(bw * Math.max(0, Math.min(100, v)) / 100.0);
                g2.setColor(c);
                g2.fillRoundRect(bx, by, Math.max(fw, bh), bh, bh, bh);
                g2.setFont(font(Font.BOLD, 13));
                g2.setColor(TEXT);
                String t = String.format("%.2f%%", v);
                g2.drawString(t, bx + bw + 14, h / 2 + g2.getFontMetrics().getAscent() / 2 - 1);
                g2.dispose();
                return;
            }

            g2.dispose();
            super.paintComponent(g);
        }
    }

    /** Thin, rounded, dark scrollbar. */
    static class SlimScrollBarUI extends BasicScrollBarUI {
        @Override
        protected void configureScrollBarColors() {
            thumbColor = BORDER_LIGHT;
            trackColor = PANEL;
        }

        private JButton zero() {
            JButton b = new JButton();
            Dimension d = new Dimension(0, 0);
            b.setPreferredSize(d);
            b.setMinimumSize(d);
            b.setMaximumSize(d);
            return b;
        }

        @Override
        protected JButton createDecreaseButton(int orientation) {
            return zero();
        }

        @Override
        protected JButton createIncreaseButton(int orientation) {
            return zero();
        }

        @Override
        protected void paintTrack(Graphics g, JComponent c, Rectangle r) {
            // transparent
        }

        @Override
        protected void paintThumb(Graphics g, JComponent c, Rectangle r) {
            if (r.isEmpty() || !scrollbar.isEnabled()) return;
            Graphics2D g2 = aa(g);
            g2.setColor(thumbColor);
            g2.fillRoundRect(r.x + 1, r.y + 2, r.width - 2, r.height - 4, 8, 8);
            g2.dispose();
        }
    }

    // ===================================================================
    //  Entry point
    // ===================================================================
    public static void main(String[] args) {
        System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");

        SwingUtilities.invokeLater(() -> {

            JPasswordField passwordField = new JPasswordField();

            int option = JOptionPane.showConfirmDialog(
                    null,
                    passwordField,
                    "Enter PostgreSQL Password",
                    JOptionPane.OK_CANCEL_OPTION
            );

            if (option != JOptionPane.OK_OPTION) {
                return;
            }

            String password = new String(passwordField.getPassword());

            try {
                HarDashboard dashboard = new HarDashboard(password);
                dashboard.setVisible(true);

            } catch (SQLException error) {
                JOptionPane.showMessageDialog(
                        null,
                        "Database connection failed:\n" + error.getMessage(),
                        "Connection Error",
                        JOptionPane.ERROR_MESSAGE
                );
            }
        });
    }
}