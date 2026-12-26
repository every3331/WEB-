package com.dongjian;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.UUID;

@SpringBootApplication
public class DongjianApplication {

    public static void main(String[] args) {
        ensureWritableTempDir();
        SpringApplication.run(DongjianApplication.class, args);
    }

    /**
     * 某些 Windows 主机上当前用户的 %TEMP% 不可写，Tomcat 会因无法创建 tempDir/docbase 而启动失败。
     * 启动前探测 java.io.tmpdir；不可写时尝试回退到 <工作目录>/.tmp，并设置 server.tomcat.basedir。
     * 注意：JDK 可能在启动早期已缓存临时目录，最稳妥的方式仍是启动参数
     * `-Djava.io.tmpdir=<可写目录>`。
     */
    private static void ensureWritableTempDir() {
        String current = System.getProperty("java.io.tmpdir");
        if (isWritable(current)) {
            return;
        }
        try {
            Path fallback = Paths.get(System.getProperty("user.dir", "."), ".tmp").toAbsolutePath().normalize();
            Files.createDirectories(fallback);
            if (!isWritable(fallback.toString())) {
                return;
            }
            System.setProperty("java.io.tmpdir", fallback.toString());
            System.err.println("[dongjian] java.io.tmpdir 不可写，已回退到 " + fallback);

            if (System.getProperty("server.tomcat.basedir") == null) {
                Path tomcatBase = fallback.resolve("tomcat");
                Files.createDirectories(tomcatBase);
                System.setProperty("server.tomcat.basedir", tomcatBase.toString());
                System.err.println("[dongjian] server.tomcat.basedir 设置为 " + tomcatBase);
            }
        } catch (Exception ignored) {
            // 保留原值，交给 Spring Boot 报出原始错误
        }
    }

    /** 用普通文件探测写权限，避免调用 Files.createTempFile 提前初始化 JDK 的临时目录缓存。 */
    private static boolean isWritable(String dir) {
        if (dir == null || dir.isBlank()) {
            return false;
        }
        try {
            Path path = Paths.get(dir);
            Files.createDirectories(path);
            Path probe = path.resolve("dongjian-probe-" + UUID.randomUUID() + ".tmp");
            Files.createFile(probe);
            Files.deleteIfExists(probe);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
