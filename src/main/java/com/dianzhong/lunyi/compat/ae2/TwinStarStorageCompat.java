package com.dianzhong.lunyi.compat.ae2;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigInteger;
import java.util.function.BiConsumer;

import appeng.api.config.Actionable;
import appeng.api.networking.security.IActionSource;
import appeng.api.stacks.AEKey;
import appeng.me.storage.DelegatingMEInventory;
import com.dianzhong.lunyi.ae2lunyi;
import net.neoforged.fml.ModList;
import org.jetbrains.annotations.Nullable;

/**
 * 与引力科技（{@code twinstar} / {@code ae2_gvt}）{@code IBigStorage} 的零强依赖双向桥接。
 * <p>
 * <ul>
 *   <li>正向：运行时检测到 {@code twinstar} 已加载时，通过动态代理把银河之心（{@link InfiniteStorageCell}）与
 *       虚空相位盘（{@link VoidPhaseCell}）注册进 {@code StorageAdapters}，供双星引擎直接大数读写；</li>
 *   <li>反向：通过 {@link #adaptBigStorage(Object)} 将引力科技黑洞存储元件（{@code BlackHoleCellInventory}）、
 *       {@code BigStorageBlockEntity} 及任何注册到 {@code StorageAdapters} 的大数/无限存储暴露给轮椅与星渊仪 CPU。</li>
 * </ul>
 */
final class TwinStarStorageCompat {
    private static final String TWINSTAR_MODID = "twinstar";
    private static final String STORAGE_ADAPTERS_CLASS = "com.lumina.twinstar.api.StorageAdapters";
    private static final String STORAGE_ADAPTER_CLASS = "com.lumina.twinstar.api.StorageAdapter";
    private static final String BIG_STORAGE_CLASS = "com.lumina.twinstar.api.IBigStorage";

    @Nullable
    private static Method delegatingGetDelegate;
    private static boolean delegateLookupDone;

    private static volatile boolean twinStarLookupDone;
    @Nullable
    private static volatile Class<?> twinStarBigStorageIface;
    @Nullable
    private static volatile Method twinStarAdaptersOf;
    @Nullable
    private static volatile Method twinStarGetAmount;
    @Nullable
    private static volatile Method twinStarIsEndless;
    @Nullable
    private static volatile Method twinStarInsertBig;
    @Nullable
    private static volatile Method twinStarExtractBig;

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
                            VoidPhaseCell voidCell = unwrapVoidCell(args[0]);
                            if (voidCell != null) {
                                return createVoidPhaseProxy(cl, bigStorageIface, voidCell);
                            }
                        }
                        if (method.isDefault()) {
                            return InvocationHandler.invokeDefault(proxy, method, args);
                        }
                        return null;
                    });

            Method register = adaptersClass.getMethod("register", adapterIface);
            register.invoke(null, adapterProxy);
            ae2lunyi.LOGGER.info("Registered InfiniteStorageCell & VoidPhaseCell with TwinStar IBigStorage adapter.");
        } catch (Throwable t) {
            ae2lunyi.LOGGER.warn("Failed to register TwinStar IBigStorage adapter", t);
        }
    }

    /**
     * 尝试通过 TwinStar {@code StorageAdapters.of(storage)}（或直接的 {@code IBigStorage} 实例）
     * 将任意存储对象适配为 {@link MeInfiniteCellBridge.BigStorageHandle}。
     */
    @Nullable
    static MeInfiniteCellBridge.BigStorageHandle adaptBigStorage(@Nullable Object storage) {
        if (storage == null) {
            return null;
        }
        // 本模组自己的银河之心与虚空相位盘已有零反射直连路径，不重复包代理
        if (unwrapCell(storage) != null || unwrapVoidCell(storage) != null) {
            return null;
        }
        resolveTwinStarApi();
        Class<?> bigIface = twinStarBigStorageIface;
        Method getAmount = twinStarGetAmount;
        Method isEndless = twinStarIsEndless;
        Method insertBig = twinStarInsertBig;
        Method extractBig = twinStarExtractBig;
        if (bigIface == null || getAmount == null || isEndless == null || insertBig == null || extractBig == null) {
            return null;
        }
        Object adapted = null;
        if (bigIface.isInstance(storage)) {
            adapted = storage;
        } else {
            Method adaptersOf = twinStarAdaptersOf;
            if (adaptersOf != null) {
                try {
                    adapted = adaptersOf.invoke(null, storage);
                } catch (Throwable ignored) {
                    adapted = null;
                }
            }
        }
        if (adapted == null || !bigIface.isInstance(adapted)) {
            return null;
        }
        // 如果适配器返回的是我们自己注册的动态代理，跳过避免循环
        if (Proxy.isProxyClass(adapted.getClass())
                && adapted.toString().startsWith("TwinStarInfiniteStorageCellAdapter@")) {
            return null;
        }
        Object target = adapted;
        return new MeInfiniteCellBridge.BigStorageHandle() {
            @Override
            public boolean isEndless(AEKey key) {
                try {
                    return Boolean.TRUE.equals(isEndless.invoke(target, key));
                } catch (Throwable ignored) {
                    return false;
                }
            }

            @Override
            public BigInteger getAmount(AEKey key) {
                try {
                    Object res = getAmount.invoke(target, key);
                    return res instanceof BigInteger bi && bi.signum() > 0 ? bi : BigInteger.ZERO;
                } catch (Throwable ignored) {
                    return BigInteger.ZERO;
                }
            }

            @Override
            public BigInteger insertBig(AEKey key, BigInteger amount, boolean simulate) {
                if (amount == null || amount.signum() <= 0) {
                    return BigInteger.ZERO;
                }
                try {
                    Object res = insertBig.invoke(target, key, amount, simulate);
                    return res instanceof BigInteger bi && bi.signum() > 0 ? bi : BigInteger.ZERO;
                } catch (Throwable ignored) {
                    return BigInteger.ZERO;
                }
            }

            @Override
            public BigInteger extractBig(AEKey key, BigInteger amount, boolean simulate) {
                if (amount == null || amount.signum() <= 0) {
                    return BigInteger.ZERO;
                }
                try {
                    Object res = extractBig.invoke(target, key, amount, simulate);
                    return res instanceof BigInteger bi && bi.signum() > 0 ? bi : BigInteger.ZERO;
                } catch (Throwable ignored) {
                    return BigInteger.ZERO;
                }
            }
        };
    }

    private static void resolveTwinStarApi() {
        if (twinStarLookupDone) {
            return;
        }
        synchronized (TwinStarStorageCompat.class) {
            if (twinStarLookupDone) {
                return;
            }
            try {
                ClassLoader cl = TwinStarStorageCompat.class.getClassLoader();
                Class<?> bigIface = Class.forName(BIG_STORAGE_CLASS, false, cl);
                Class<?> adaptersClass = Class.forName(STORAGE_ADAPTERS_CLASS, false, cl);
                twinStarBigStorageIface = bigIface;
                twinStarAdaptersOf = adaptersClass.getMethod("of", Object.class);
                twinStarGetAmount = bigIface.getMethod("getAmount", AEKey.class);
                twinStarIsEndless = bigIface.getMethod("isEndless", AEKey.class);
                twinStarInsertBig = bigIface.getMethod("insertBig", AEKey.class, BigInteger.class, boolean.class);
                twinStarExtractBig = bigIface.getMethod("extractBig", AEKey.class, BigInteger.class, boolean.class);
            } catch (Throwable ignored) {
                twinStarBigStorageIface = null;
                twinStarAdaptersOf = null;
                twinStarGetAmount = null;
                twinStarIsEndless = null;
                twinStarInsertBig = null;
                twinStarExtractBig = null;
            } finally {
                twinStarLookupDone = true;
            }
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
                        case "isEndless" -> Boolean.FALSE;
                        case "insertBig" -> cell.insertBig((AEKey) args[0], (BigInteger) args[1], (Boolean) args[2]);
                        case "extractBig" -> cell.extractBig((AEKey) args[0], (BigInteger) args[1], (Boolean) args[2]);
                        case "forEachStored" -> {
                            @SuppressWarnings("unchecked")
                            BiConsumer<AEKey, BigInteger> consumer = (BiConsumer<AEKey, BigInteger>) args[0];
                            cell.forEachStored(consumer);
                            yield null;
                        }
                        default -> method.isDefault() ? InvocationHandler.invokeDefault(proxy, method, args) : null;
                    };
                });
    }

    private static Object createVoidPhaseProxy(ClassLoader cl, Class<?> bigStorageIface, VoidPhaseCell cell) {
        return Proxy.newProxyInstance(
                cl,
                new Class<?>[]{bigStorageIface},
                (proxy, method, args) -> {
                    if (method.getDeclaringClass() == Object.class) {
                        return handleObjectMethod(proxy, method, args);
                    }
                    return switch (method.getName()) {
                        case "getAmount" -> BigInteger.ZERO;
                        case "isEndless" -> cell.supplies((AEKey) args[0]);
                        case "insertBig" -> BigInteger.ZERO;
                        case "extractBig" -> {
                            AEKey key = (AEKey) args[0];
                            BigInteger amount = (BigInteger) args[1];
                            yield amount != null && amount.signum() > 0 && cell.supplies(key)
                                    ? amount : BigInteger.ZERO;
                        }
                        case "forEachStored" -> null;
                        default -> method.isDefault() ? InvocationHandler.invokeDefault(proxy, method, args) : null;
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
    static VoidPhaseCell unwrapVoidCell(@Nullable Object storage) {
        Object cur = storage;
        for (int depth = 0; depth < 8 && cur != null; depth++) {
            if (cur instanceof VoidPhaseCell cell) {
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
