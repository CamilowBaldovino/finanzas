package co.misfinanzas;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Locale;

class Db extends SQLiteOpenHelper {
    static final long DIA = 86400000L;
    static final String ES_GASTO = "tipo IN (1,3) AND interno=0 AND borrado=0";
    private static Db unica;

    static synchronized Db de(Context c) {
        if (unica == null) unica = new Db(c.getApplicationContext());
        return unica;
    }

    private Db(Context c) { super(c, "finanzas.db", null, 1); }

    @Override public void onCreate(SQLiteDatabase d) {
        d.execSQL("CREATE TABLE mov(id INTEGER PRIMARY KEY, clave TEXT UNIQUE, fecha INTEGER, tipo INTEGER, banco TEXT, monto INTEGER, comercio TEXT, categoria TEXT, texto TEXT, interno INTEGER DEFAULT 0, borrado INTEGER DEFAULT 0)");
        d.execSQL("CREATE INDEX mov_fecha ON mov(fecha)");
        d.execSQL("CREATE TABLE cuenta(nombre TEXT PRIMARY KEY, base INTEGER, desde INTEGER)");
        d.execSQL("CREATE TABLE sub(id INTEGER PRIMARY KEY, nombre TEXT, monto INTEGER, proxima INTEGER, meses INTEGER, aviso INTEGER)");
        d.execSQL("CREATE TABLE regla(comercio TEXT PRIMARY KEY, categoria TEXT)");
        d.execSQL("CREATE TABLE config(k TEXT PRIMARY KEY, v TEXT)");
        d.execSQL("CREATE TABLE raro(clave TEXT PRIMARY KEY, fecha INTEGER, texto TEXT)");
    }

    @Override public void onUpgrade(SQLiteDatabase d, int a, int b) { }

    static class Mov {
        long id, fecha, monto; int tipo; String banco, comercio, categoria, texto; boolean interno;
        long signo() { return tipo == Parser.INGRESO ? monto : tipo == Parser.RECHAZADO ? 0 : -monto; }
        boolean esGasto() { return !interno && (tipo == Parser.GASTO || tipo == Parser.TRANSFERENCIA); }
    }

    static class Sub { long id, monto, proxima; int meses, aviso; String nombre; }

    // ---------- movimientos ----------

    /** Devuelve el id nuevo, o -1 si ya estaba. */
    long agregar(String clave, long fecha, int tipo, String banco, long monto, String comercio, String categoria, String texto, boolean interno) {
        ContentValues v = new ContentValues();
        v.put("clave", clave); v.put("fecha", fecha); v.put("tipo", tipo); v.put("banco", banco); v.put("monto", monto);
        v.put("comercio", comercio); v.put("categoria", categoria); v.put("texto", texto); v.put("interno", interno ? 1 : 0);
        return getWritableDatabase().insertWithOnConflict("mov", null, v, SQLiteDatabase.CONFLICT_IGNORE);
    }

    List<Mov> movs(String donde, String[] args, int limite) {
        List<Mov> r = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,fecha,tipo,banco,monto,comercio,categoria,texto,interno FROM mov WHERE borrado=0 AND "
                + donde + " ORDER BY fecha DESC, id DESC LIMIT " + limite, args)) {
            while (c.moveToNext()) {
                Mov m = new Mov();
                m.id = c.getLong(0); m.fecha = c.getLong(1); m.tipo = c.getInt(2); m.banco = c.getString(3); m.monto = c.getLong(4);
                m.comercio = c.getString(5); m.categoria = c.getString(6); m.texto = c.getString(7); m.interno = c.getInt(8) == 1;
                r.add(m);
            }
        }
        return r;
    }

    /** Si salio y entro la misma plata en bancos distintos casi al tiempo, es un traslado propio y no un gasto. */
    void emparejar(long id) {
        List<Mov> l = movs("id=" + id, null, 1);
        if (l.isEmpty()) return;
        Mov m = l.get(0);
        if (m.interno || (m.tipo != Parser.INGRESO && m.tipo != Parser.TRANSFERENCIA)) return;
        int otro = m.tipo == Parser.INGRESO ? Parser.TRANSFERENCIA : Parser.INGRESO;
        List<Mov> p = movs("tipo=" + otro + " AND interno=0 AND monto=" + m.monto + " AND banco<>? AND ABS(fecha-" + m.fecha + ")<600000",
                new String[]{m.banco}, 1);
        if (!p.isEmpty()) { interno(m.id, true); interno(p.get(0).id, true); }
    }

    void interno(long id, boolean si) { getWritableDatabase().execSQL("UPDATE mov SET interno=" + (si ? 1 : 0) + " WHERE id=" + id); }

    void borrar(long id) { getWritableDatabase().execSQL("UPDATE mov SET borrado=1 WHERE id=" + id); }

    /** Los nombres genericos ("Compra con DaviPlata") no se aprenden: cada compra puede ser distinta. */
    void categoria(Mov m, String cat) {
        SQLiteDatabase d = getWritableDatabase();
        boolean generico = m.comercio.startsWith("Compra con ") || m.comercio.equals("Transferencia") || m.tipo == Parser.INGRESO;
        if (generico) { d.execSQL("UPDATE mov SET categoria=? WHERE id=?", new Object[]{cat, m.id}); return; }
        d.execSQL("INSERT OR REPLACE INTO regla VALUES(?,?)", new Object[]{m.comercio, cat});
        d.execSQL("UPDATE mov SET categoria=? WHERE comercio=?", new Object[]{cat, m.comercio});
    }

    void nombre(long id, String n) { getWritableDatabase().execSQL("UPDATE mov SET comercio=? WHERE id=?", new Object[]{n, id}); }

    String categoriaDe(String comercio, int tipo) {
        String r = texto("SELECT categoria FROM regla WHERE comercio=?", comercio);
        return r != null ? r : Parser.categoria(comercio, tipo);
    }

    void raro(String clave, long fecha, String texto) {
        getWritableDatabase().execSQL("INSERT OR IGNORE INTO raro VALUES(?,?,?)", new Object[]{clave, fecha, texto});
    }

    boolean existe(String clave) { return numero("SELECT COUNT(*) FROM mov WHERE clave=?", clave) > 0; }

    /** El mismo movimiento avisado por el otro medio (SMS o notificacion). Incluye borrados, para no revivirlos. 0 si no hay. */
    long gemelo(String banco, int tipo, long monto, long fecha, boolean buscarNotificacion) {
        String mismos = tipo == Parser.INGRESO ? "=2" : tipo == Parser.RECHAZADO ? "=5" : " IN (1,3,4)";
        return numero("SELECT id FROM mov WHERE banco=? AND monto=" + monto + " AND tipo" + mismos + " AND clave" + (buscarNotificacion ? "" : " NOT")
                + " LIKE 'n:%' AND clave NOT LIKE 'manual:%' AND clave NOT LIKE '%:e' AND ABS(fecha-" + fecha + ")<600000 ORDER BY ABS(fecha-" + fecha + ") LIMIT 1", banco);
    }

    /** La notificacion volvio a salir igual: no es otro movimiento. */
    boolean repetida(String texto, long fecha) {
        return numero("SELECT COUNT(*) FROM mov WHERE clave LIKE 'n:%' AND texto=? AND ABS(fecha-" + fecha + ")<120000", texto) > 0;
    }

    /** Llego el SMS de algo ya registrado por notificacion: queda un solo movimiento, con el mejor nombre. */
    void confirmar(long id, String clave, String comercio, String categoria, String texto) {
        List<Mov> l = movs("id=" + id, null, 1);
        SQLiteDatabase d = getWritableDatabase();
        d.execSQL("UPDATE mov SET clave=? WHERE id=?", new Object[]{clave, id});
        if (!l.isEmpty() && generico(l.get(0).comercio) && !generico(comercio))
            d.execSQL("UPDATE mov SET comercio=?, categoria=?, texto=? WHERE id=?", new Object[]{comercio, categoria, texto, id});
    }

    static boolean generico(String c) {
        return c.startsWith("Compra con ") || c.equals("Transferencia") || c.equals("Dinero recibido") || c.equals("Retiro");
    }

    void noEsRaro(String clave) { getWritableDatabase().execSQL("DELETE FROM raro WHERE clave=?", new Object[]{clave}); }

    List<String> raros() {
        List<String> r = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT texto FROM raro ORDER BY fecha DESC LIMIT 30", null)) {
            while (c.moveToNext()) r.add(c.getString(0));
        }
        return r;
    }

    // ---------- totales ----------

    long numero(String sql, String... a) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, a)) { return c.moveToFirst() ? c.getLong(0) : 0; }
    }

    String texto(String sql, String... a) {
        try (Cursor c = getReadableDatabase().rawQuery(sql, a)) { return c.moveToFirst() ? c.getString(0) : null; }
    }

    static long inicioMes(int despl) {
        Calendar c = Calendar.getInstance();
        c.set(Calendar.DAY_OF_MONTH, 1);
        c.set(Calendar.HOUR_OF_DAY, 0); c.set(Calendar.MINUTE, 0); c.set(Calendar.SECOND, 0); c.set(Calendar.MILLISECOND, 0);
        c.add(Calendar.MONTH, despl);
        return c.getTimeInMillis();
    }

    private static String mes(int d) { return " AND fecha>=" + inicioMes(d) + " AND fecha<" + inicioMes(d + 1); }

    long gastado(int mes) { return numero("SELECT COALESCE(SUM(monto),0) FROM mov WHERE " + ES_GASTO + mes(mes)); }

    long ingresado(int mes) { return numero("SELECT COALESCE(SUM(monto),0) FROM mov WHERE tipo=2 AND interno=0 AND borrado=0" + mes(mes)); }

    long gastadoEn(String cat, int mes) { return numero("SELECT COALESCE(SUM(monto),0) FROM mov WHERE " + ES_GASTO + mes(mes) + " AND categoria=?", cat); }

    // ---------- cuentas ----------

    boolean tieneSaldo(String cuenta) { return numero("SELECT COUNT(*) FROM cuenta WHERE nombre=?", cuenta) > 0; }

    void ponerSaldo(String cuenta, long base) {
        getWritableDatabase().execSQL("INSERT OR REPLACE INTO cuenta VALUES(?,?,?)", new Object[]{cuenta, base, System.currentTimeMillis()});
    }

    /** Saldo que escribiste + todo lo que entro o salio despues. */
    long saldo(String cuenta) {
        return numero("SELECT c.base + COALESCE((SELECT SUM(CASE m.tipo WHEN 2 THEN m.monto WHEN 5 THEN 0 ELSE -m.monto END) FROM mov m "
                + "WHERE m.banco=c.nombre AND m.borrado=0 AND m.fecha>c.desde),0) FROM cuenta c WHERE c.nombre=?", cuenta);
    }

    // ---------- configuracion ----------

    String cfg(String k) { return texto("SELECT v FROM config WHERE k=?", k); }

    long cfgNum(String k) { String v = cfg(k); return v == null ? 0 : Long.parseLong(v); }

    void cfg(String k, Object v) { getWritableDatabase().execSQL("INSERT OR REPLACE INTO config VALUES(?,?)", new Object[]{k, String.valueOf(v)}); }

    // ---------- suscripciones ----------

    List<Sub> subs() {
        List<Sub> r = new ArrayList<>();
        try (Cursor c = getReadableDatabase().rawQuery("SELECT id,nombre,monto,proxima,meses,aviso FROM sub ORDER BY proxima", null)) {
            while (c.moveToNext()) {
                Sub s = new Sub();
                s.id = c.getLong(0); s.nombre = c.getString(1); s.monto = c.getLong(2); s.proxima = c.getLong(3); s.meses = c.getInt(4); s.aviso = c.getInt(5);
                r.add(s);
            }
        }
        return r;
    }

    void guardar(Sub s) {
        ContentValues v = new ContentValues();
        if (s.id > 0) v.put("id", s.id);
        v.put("nombre", s.nombre); v.put("monto", s.monto); v.put("proxima", s.proxima); v.put("meses", s.meses); v.put("aviso", s.aviso);
        getWritableDatabase().insertWithOnConflict("sub", null, v, SQLiteDatabase.CONFLICT_REPLACE);
    }

    void borrarSub(long id) { getWritableDatabase().execSQL("DELETE FROM sub WHERE id=" + id); }

    static long sumarMeses(long f, int n) {
        Calendar c = Calendar.getInstance();
        c.setTimeInMillis(f);
        c.add(Calendar.MONTH, n);
        return c.getTimeInMillis();
    }

    static boolean mismoNombre(String a, String b) {
        a = Parser.plano(a).toLowerCase(Locale.ROOT); b = Parser.plano(b).toLowerCase(Locale.ROOT);
        return a.length() > 2 && b.length() > 2 && (a.contains(b) || b.contains(a));
    }

    /** Si llego el cobro de una suscripcion, corre la fecha al siguiente periodo. */
    void pagoDeSub(String comercio, long fecha, long monto) {
        for (Sub s : subs()) if (mismoNombre(s.nombre, comercio) && fecha > s.proxima - 10 * DIA) {
            s.proxima = sumarMeses(fecha, s.meses);
            s.monto = monto;
            guardar(s);
        }
    }

    /** Cobros que parecen suscripcion y todavia no estan registrados. */
    List<Sub> sugerencias() {
        List<Sub> r = new ArrayList<>(), ya = subs();
        List<String> vistos = new ArrayList<>();
        for (Mov m : movs("tipo IN (1,5) AND fecha>" + (System.currentTimeMillis() - 65 * DIA), null, 400)) {
            if (vistos.contains(m.comercio) || m.comercio.startsWith("Compra con ")) continue;
            vistos.add(m.comercio);
            boolean es = "Suscripciones".equals(m.categoria);
            if (!es) for (Mov v : movs("tipo=1 AND comercio=? AND monto=" + m.monto, new String[]{m.comercio}, 20)) {
                long d = (m.fecha - v.fecha) / DIA;
                if (d >= 27 && d <= 33) es = true;
            }
            for (Sub s : ya) if (mismoNombre(s.nombre, m.comercio)) es = false;
            if (!es || "1".equals(cfg("nosub:" + m.comercio))) continue;
            Sub s = new Sub();
            s.nombre = m.comercio; s.monto = m.monto; s.meses = 1; s.aviso = 3; s.proxima = m.fecha;
            while (s.proxima < System.currentTimeMillis()) s.proxima = sumarMeses(s.proxima, 1);
            r.add(s);
        }
        return r;
    }
}
