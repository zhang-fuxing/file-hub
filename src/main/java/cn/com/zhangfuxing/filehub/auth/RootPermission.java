package cn.com.zhangfuxing.filehub.auth;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;

public enum RootPermission {
    READ(1),
    WRITE(2),
    DELETE(4);

    private final int mask;

    RootPermission(int mask) {
        this.mask = mask;
    }

    public int mask() {
        return mask;
    }

    public boolean granted(int permissionMask) {
        return (permissionMask & mask) != 0;
    }

    public static int maskOf(Collection<RootPermission> permissions) {
        int mask = 0;
        if (permissions != null) {
            for (RootPermission permission : permissions) {
                if (permission != null) {
                    mask |= permission.mask();
                }
            }
        }
        return mask;
    }

    public static int parseNames(Collection<String> names) {
        if (names == null) {
            return 0;
        }
        int mask = 0;
        for (String name : names) {
            if (name == null || name.isBlank()) {
                continue;
            }
            try {
                mask |= RootPermission.valueOf(name.trim().toUpperCase(Locale.ROOT)).mask();
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("未知的目录权限: " + name);
            }
        }
        return mask;
    }

    public static List<String> names(int mask) {
        List<String> result = new ArrayList<>(3);
        for (RootPermission permission : values()) {
            if (permission.granted(mask)) {
                result.add(permission.name());
            }
        }
        return result;
    }

    public static int allMask() {
        return READ.mask | WRITE.mask | DELETE.mask;
    }
}