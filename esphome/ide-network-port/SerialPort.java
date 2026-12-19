package com.fazecast.jSerialComm;

import java.io.*;
import java.lang.reflect.*;
import java.net.*;
import java.util.*;

/** Stand-in for jSerialComm in the dScript IDE. Adds ports that reach a board over TCP (ESPHome uart_tcp).
 *  Real COM ports are passed on to the original library. Settings (system properties):
 *  dscript.net = NAME=host:port[,NAME=host:port...]   dscript.serial = path of the original jSerialComm jar */
public final class SerialPort {
    private static final byte[] GET_VER = "{dScript Cmd}\u0001".getBytes();
    private static final Map<String, InetSocketAddress> NET = new LinkedHashMap<>();
    private static final Set<String> OPEN = Collections.synchronizedSet(new HashSet<>());
    private static Class<?> real;

    static {
        for (String e : System.getProperty("dscript.net", "").split(",")) {
            int a = e.indexOf('='), b = e.lastIndexOf(':');
            if (a > 0 && b > a) NET.put(e.substring(0, a).trim(), new InetSocketAddress(e.substring(a + 1, b).trim(), Integer.parseInt(e.substring(b + 1).trim())));
        }
        String jar = System.getProperty("dscript.serial", "");
        if (!jar.isEmpty()) {
            try {
                real = new URLClassLoader(new URL[]{new File(jar).toURI().toURL()}, ClassLoader.getPlatformClassLoader()).loadClass("com.fazecast.jSerialComm.SerialPort");
            } catch (Throwable t) { System.err.println("Real COM ports not available: " + t); }
        }
    }

    private final String name;
    private final Object port;      // port of the original library, null for a network port
    private Socket socket;
    private int readTimeout = 5000;

    private SerialPort(String name, Object port) { this.name = name; this.port = port; }

    private static Object call(Object target, String method, Class<?>[] types, Object... args) {
        try { return real.getMethod(method, types).invoke(target, args); }
        catch (InvocationTargetException e) { throw new RuntimeException(e.getCause()); }
        catch (ReflectiveOperationException e) { throw new RuntimeException(e); }
    }

    /** A network port exists only while the board behind it answers. The IDE relies on this after a restart of the board. */
    private static boolean answers(InetSocketAddress a) {
        try (Socket s = new Socket()) {
            s.connect(a, 1500); s.setSoTimeout(1000); s.getOutputStream().write(GET_VER);
            byte[] r = s.getInputStream().readNBytes(6);
            return r.length == 6 && r[0] == '{' && r[1] == 'd' && r[5] == '}';
        } catch (IOException e) { return false; }
    }

    public static SerialPort[] getCommPorts() {
        List<SerialPort> l = new ArrayList<>();
        NET.forEach((n, a) -> { if (OPEN.contains(n) || answers(a)) l.add(new SerialPort(n, null)); });
        if (real != null) {
            try { for (Object p : (Object[]) call(null, "getCommPorts", new Class<?>[0])) l.add(new SerialPort((String) call(p, "getSystemPortName", new Class<?>[0]), p)); }
            catch (RuntimeException e) { System.err.println("COM port list: " + e); }
        }
        return l.toArray(new SerialPort[0]);
    }

    public static SerialPort getCommPort(String n) {
        if (NET.containsKey(n)) return new SerialPort(n, null);
        if (real == null) return null;
        return new SerialPort(n, call(null, "getCommPort", new Class<?>[]{String.class}, n));
    }

    public String getSystemPortName() { return name; }

    public String getDescriptivePortName() {
        return port == null ? "dScript board at " + NET.get(name) : (String) call(port, "getDescriptivePortName", new Class<?>[0]);
    }

    public boolean openPort() {
        if (port != null) return (Boolean) call(port, "openPort", new Class<?>[0]);
        try {
            Socket s = new Socket(); s.setTcpNoDelay(true); s.connect(NET.get(name), 3000);
            socket = s; OPEN.add(name); return true;
        } catch (IOException e) { socket = null; return false; }
    }

    public boolean isOpen() {
        return port != null ? (Boolean) call(port, "isOpen", new Class<?>[0]) : socket != null && !socket.isClosed();
    }

    public boolean closePort() {
        if (port != null) return (Boolean) call(port, "closePort", new Class<?>[0]);
        OPEN.remove(name);
        if (socket == null) return true;
        try { Thread.sleep(150); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }   // let the last command reach the board
        try { socket.close(); } catch (IOException e) { return false; } finally { socket = null; }
        return true;
    }

    public boolean setComPortTimeouts(int mode, int read, int write) {
        if (port != null) return (Boolean) call(port, "setComPortTimeouts", new Class<?>[]{int.class, int.class, int.class}, mode, read, write);
        readTimeout = read; return true;
    }

    public int writeBytes(byte[] b, int n) {
        if (port != null) return (Integer) call(port, "writeBytes", new Class<?>[]{byte[].class, int.class}, b, n);
        try { socket.getOutputStream().write(b, 0, n); return n; } catch (IOException | NullPointerException e) { return -1; }
    }

    public int readBytes(byte[] b, int n) {
        if (port != null) return (Integer) call(port, "readBytes", new Class<?>[]{byte[].class, int.class}, b, n);
        long end = System.nanoTime() + readTimeout * 1000000L; int got = 0;
        try {
            while (got < n) {
                int left = (int) ((end - System.nanoTime()) / 1000000L);
                if (left <= 0) break;
                socket.setSoTimeout(left);
                int k = socket.getInputStream().read(b, got, n - got);
                if (k < 0) break;
                got += k;
            }
        } catch (SocketTimeoutException e) { return got; } catch (IOException | NullPointerException e) { return -1; }
        return got;
    }
}
