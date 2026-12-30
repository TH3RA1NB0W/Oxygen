package org.oxygen.injection;

import net.minecraft.launchwrapper.Launch;
import net.minecraft.launchwrapper.LaunchClassLoader;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

public final class NestedJarLoader {

    private static final String NESTED_PREFIX = "META-INF/jar/";
    private static final String CACHE_DIR = "config/oxygen/libs";
    /** Bump when the extraction/filtering rules change so stale cached jars are re-extracted. */
    private static final String STAMP_VERSION = "clean2";

    private NestedJarLoader() {
    }

    public static void load() {
        try {
            File selfJar = selfJar();
            if (selfJar == null) {
                return;
            }

            File cacheDir = new File(System.getProperty("user.dir", "."), CACHE_DIR);
            List<URL> urls = extract(selfJar, cacheDir);
            if (urls.isEmpty()) {
                return;
            }

            LaunchClassLoader loader = Launch.classLoader;
            if (loader == null) {
                ClassLoader contextLoader = NestedJarLoader.class.getClassLoader();
                if (!(contextLoader instanceof LaunchClassLoader)) {
                    return;
                }
                loader = (LaunchClassLoader) contextLoader;
            }
            for (URL url : urls) {
                loader.addURL(url);
            }
        } catch (Throwable t) {
            System.err.println("[Oxygen] 嵌套依赖加载失败: " + t);
            t.printStackTrace();
        }
    }

    private static File selfJar() {
        try {
            URL resource = NestedJarLoader.class.getResource("NestedJarLoader.class");
            if (resource != null) {
                String spec = resource.toString();
                if (spec.startsWith("jar:")) {
                    int separator = spec.indexOf("!/");
                    if (separator > 4) {
                        URL jarUrl = new URL(spec.substring(4, separator));
                        File file = new File(jarUrl.toURI());
                        if (file.isFile()) {
                            return file;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }

        try {
            ClassLoader loader = NestedJarLoader.class.getClassLoader();
            if (loader instanceof URLClassLoader) {
                for (URL url : ((URLClassLoader) loader).getURLs()) {
                    if (!"file".equalsIgnoreCase(url.getProtocol())) {
                        continue;
                    }
                    File candidate;
                    try {
                        candidate = new File(url.toURI());
                    } catch (Exception e) {
                        continue;
                    }
                    if (candidate.isFile()
                            && candidate.getName().toLowerCase(Locale.ROOT).endsWith(".jar")
                            && containsNestedJars(candidate)) {
                        return candidate;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    private static boolean containsNestedJars(File jarFile) {
        JarFile jar = null;
        try {
            jar = new JarFile(jarFile);
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                String name = entries.nextElement().getName();
                if (name.startsWith(NESTED_PREFIX) && name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (jar != null) {
                try {
                    jar.close();
                } catch (IOException ignored) {
                }
            }
        }
        return false;
    }

    private static List<URL> extract(File selfJar, File cacheDir) throws IOException {
        List<URL> urls = new ArrayList<URL>();
        JarFile jar = new JarFile(selfJar);
        try {
            Enumeration<JarEntry> entries = jar.entries();
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                String name = entry.getName();
                if (entry.isDirectory()
                        || !name.startsWith(NESTED_PREFIX)
                        || !name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    continue;
                }

                String fileName = name.substring(NESTED_PREFIX.length()).replace('/', '_');
                File target = new File(cacheDir, fileName);
                File stampFile = new File(cacheDir, fileName + ".src");
                String stamp = STAMP_VERSION + ":" + entry.getSize() + ":" + entry.getCrc();

                boolean needExtract = !target.isFile()
                        || !stamp.equals(readStamp(stampFile));

                if (needExtract) {
                    if (!cacheDir.isDirectory() && !cacheDir.mkdirs()) {
                        throw new IOException("无法创建目录: " + cacheDir);
                    }
                    writeSanitizedJar(jar.getInputStream(entry), target);
                    writeStamp(stampFile, stamp);
                }
                urls.add(target.toURI().toURL());
            }
        } finally {
            jar.close();
        }
        return urls;
    }

    /**
     * Java 9+ multi-release entries (META-INF/versions/9/module-info.class, class file version 53)
     * are ignored by the Java 8 runtime but break Forge 1.8.9's old ASM when it scans classpath
     * jars for mods, spamming "Unable to read a class file correctly / probably a corrupt zip".
     * Drop the whole META-INF/versions tree (and any stray module-info.class) while extracting.
     */
    private static boolean isStrippedEntry(String entryName) {
        if (entryName.startsWith("META-INF/versions/")) {
            return true;
        }
        return entryName.toLowerCase(Locale.ROOT).endsWith("module-info.class");
    }

    private static void writeSanitizedJar(InputStream input, File target) throws IOException {
        File temp = new File(target.getParentFile(), target.getName() + ".tmp");
        ZipInputStream zipIn = new ZipInputStream(input);
        ZipOutputStream zipOut = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(temp)));
        try {
            byte[] buffer = new byte[8192];
            ZipEntry src;
            while ((src = zipIn.getNextEntry()) != null) {
                String entryName = src.getName();
                if (!isStrippedEntry(entryName)) {
                    ZipEntry out = new ZipEntry(entryName);
                    if (src.getTime() != -1L) {
                        out.setTime(src.getTime());
                    }
                    zipOut.putNextEntry(out);
                    if (!src.isDirectory()) {
                        int read;
                        while ((read = zipIn.read(buffer)) != -1) {
                            zipOut.write(buffer, 0, read);
                        }
                    }
                    zipOut.closeEntry();
                }
                zipIn.closeEntry();
            }
        } finally {
            try {
                zipOut.close();
            } catch (IOException ignored) {
            }
            try {
                zipIn.close();
            } catch (IOException ignored) {
            }
        }
        if (target.exists() && !target.delete()) {
            throw new IOException("无法覆盖: " + target);
        }
        if (!temp.renameTo(target)) {
            throw new IOException("无法重命名: " + temp);
        }
    }

    private static String readStamp(File stampFile) {
        if (!stampFile.isFile()) {
            return null;
        }
        try {
            return new String(Files.readAllBytes(stampFile.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException ignored) {
            return null;
        }
    }

    private static void writeStamp(File stampFile, String stamp) throws IOException {
        File temp = new File(stampFile.getParentFile(), stampFile.getName() + ".tmp");
        OutputStream output = new FileOutputStream(temp);
        try {
            output.write(stamp.getBytes(StandardCharsets.UTF_8));
        } finally {
            output.close();
        }
        if (stampFile.exists() && !stampFile.delete()) {
            throw new IOException("无法覆盖: " + stampFile);
        }
        if (!temp.renameTo(stampFile)) {
            throw new IOException("无法重命名: " + temp);
        }
    }
}
