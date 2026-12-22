package com.dianzhong.lunyi.compat.ae2;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.function.BiConsumer;

import appeng.api.stacks.AEKey;
import appeng.me.storage.DelegatingMEInventory;
import com.dianzhong.lunyi.ae2lunyi;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * 与引力科技（{@code twinstar} / {@code ae2_gvt}）{@code IBigStorage} 的零强依赖桥接。
 * <p>
 * 仅在运行时检测到 {@code twinstar} 已加载时通过动态代理注册 {@code StorageAdapter}，
 * 避免对 {@code com.lumina.twinstar.*} 产生编译期或运行期强依赖。
 */
final class TwinStarStorageCompat {
    private static final String TWINSTAR_MODID = "twinstar";
    private static final String STORAGE_ADAPTERS_CLASS = "com.lumina.twinstar.api.StorageAdapters";
    private static final String STORAGE_ADAPTER_CLASS = "com.lumina.twinstar.api.StorageAdapter";
    private static final String BIG_STORAGE_CLASS = "com.lumina.twinstar.api.IBigStorage";

    @Nullable
    private static Method delegatingGetDelegate;
    private static boolean delegateLookupDone;

    private TwinStarStorageCompat() {}

    static void registerIfPresent() {
        ModList modList = ModList.get();
        if (modList == null || !modList.isLoaded(TWINSTAR_MODID)) {
            return;
        }
        try {
            ClassLoader cl = TwinStarStorageCompat.class.getClassLoader();
            Class<?> adaptersClass = Class.forName(STORAGE_ADAPTERS_CLASS, false, cl);
            Class<?> adapterIface = Class.forName(STORAGE_ADAPTER_CLASS, false, cl);
            Class<?> bigStorageIface = Class.forName(BIG_STORAGE_CLASS, false, cl);

            Object adapterProxy = Proxy.newProxyInstance(
                    cl,
                    new Class<?>[]{adapterIface},
                    (proxy, method, args) -> {
                        if (method.getDeclaringClass() == Object.class) {
                            return handleObjectMethod(proxy, method, args);
                        }
                        if (args != null && args.length == 1) {
                            InfiniteStorageCell cell = unwrapCell(args[0]);
                            if (cell != null) {
                                return createBigStorageProxy(cl, bigStorageIface, cell);
                            }
                        }
                        return null;
                    });

            Method register = adaptersClass.getMethod("register", adapterIface);
            register.invoke(null, adapterProxy);
            ae2lunyi.LOGGER.info("Registered InfiniteStorageCell with TwinStar IBigStorage adapter.");
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to register TwinStar IBigStorage adapter for InfiniteStorageCell", t);
        }
    }

    static Object createBigStorageProxy(ClassLoader cl, Class<?> bigStorageIface, InfiniteStorageCell cell) {
        return Proxy.newProxyInstance(
                cl,
                new Class<?>[]{bigStorageIface},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(proxy, method, args);
                    }
                    return switch (method.getName()) {
                        case "getAmount" -> cell.getExactAmount((AEKey) args[0]);
                        case "insertBig" -> cell.insertBig((AEKey) args[0], (BigInteger) args[1], (Boolean) args[2]);
                        case "extractBig" -> cell.extractBig((AEKey) args[0], (BigInteger) args[1], (Boolean) args[2]);
                        case "forEachStored" -> {
                            @SuppressWarnings("unchecked")
                            BiConsumer<AEKey, BigInteger> consumer = (BiConsumer<AEKey, BigInteger>) args[0];
                            cell.forEachStored(consumer);
                            yield null;
                        }
                        default -> null;
                    };
                });
    }

    @Nullable
    static InfiniteStorageCell unwrapCell(@Nullable Object storage) {
        Object cur = storage;
        for (int depth = 0; depth < 8 && cur != null; depth++) {
            if (cur instanceof InfiniteStorageCell cell) {
                return cell;
            }
            if (cur instanceof DelegatingMEInventory) {
                cur = invokeGetDelegate(cur);
            } else {
                break;
            }
        }
        return null;
    }

    @Nullable
    private static Object invokeGetDelegate(Object delegating) {
        if (!delegateLookupDone) {
            delegateLookupDone = true;
            try {
                Method m = DelegatingMEInventory.class.getDeclaredMethod("getDelegate");
                m.setAccessible(true);
                delegatingGetDelegate = m;
            } catch (Throwable ignored) {
                delegatingGetDelegate = null;
            }
        }
        if (delegatingGetDelegate == null) {
            return null;
        }
        try {
            return delegatingGetDelegate.invoke(delegating);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object handleObjectMethod(Object proxy, Method method, @Nullable Object[] args) {
        return switch (method.getName()) {
            case "toString" -> "TwinStarInfiniteStorageCellAdapter@" + Integer.toHexString(System.identityHashCode(proxy));
            case "hashCode" -> System.identityHashCode(proxy);
            case "equals" -> proxy == (args != null && args.length > 0 ? args[0] : null);
            default -> null;
        };
    }
}
