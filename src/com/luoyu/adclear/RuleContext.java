package com.luoyu.adclear;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

/** 规则执行上下文（经典 Xposed API 版，稳定优先） */
public class RuleContext {

    public final ClassLoader classLoader;
    public final String packageName;
    public final String processName;

    RuleContext(ClassLoader cl, String pkg, String proc) {
        this.classLoader = cl;
        this.packageName = pkg;
        this.processName = proc;
    }

    public Class<?> findClass(String name) {
        return XposedHelpers.findClass(name, classLoader);
    }

    public Class<?> findClassOrNull(String name) {
        try {
            return findClass(name);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 换一个 ClassLoader 的上下文（加固壳解密后 app 的 loader 才看得见真实类） */
    public RuleContext withClassLoader(ClassLoader cl) {
        return new RuleContext(cl, packageName, processName);
    }

    public boolean block(final String className, final String methodName) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        return block(clz, methodName);
    }

    /** 直接对已加载的 Class 对象拦截（类不在本上下文 loader 里时用，如插件 loader） */
    public boolean block(final Class<?> clz, final String methodName) {
        if (clz == null) {
            return false;
        }
        final String className = clz.getName();
        try {
            java.util.Set<XC_MethodHook.Unhook> hooks =
                    XposedBridge.hookAllMethods(clz, methodName, new XC_MethodReplacement() {
                        @Override
                        protected Object replaceHookedMethod(MethodHookParam param) {
                            try {
                                log(className + "." + methodName + "() blocked");
                            } catch (Throwable ignore) {
                            }
                            return defaultFor(param);
                        }
                    });
            // hookAllMethods 找不到同名方法时返回空集，不能算安装成功
            return hooks != null && !hooks.isEmpty();
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean forceReturn(final String className, final String methodName, final Object value) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        try {
            XposedBridge.hookAllMethods(clz, methodName, new XC_MethodReplacement() {
                @Override
                protected Object replaceHookedMethod(MethodHookParam param) {
                    log(className + "." + methodName + "() -> " + value);
                    return coerce(value, param);
                }
            });
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public boolean doNothing(String className, String methodName) {
        return block(className, methodName);
    }

    public boolean after(String className, String methodName, final AfterBody body) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        XposedBridge.hookAllMethods(clz, methodName, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                try {
                    body.run(param);
                } catch (Throwable t) {
                    log("after body error: " + t);
                }
            }
        });
        return true;
    }

    public boolean filterList(String className, String methodName) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        XposedBridge.hookAllMethods(clz, methodName, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                int removed = 0;
                for (int i = 0; i < param.args.length; i++) {
                    if (!(param.args[i] instanceof List)) continue;
                    try {
                        List<?> src = (List<?>) param.args[i];
                        List<Object> kept = new ArrayList<>();
                        for (Object item : src) {
                            if (isAdItem(item)) removed++;
                            else kept.add(item);
                        }
                        if (removed > 0) param.args[i] = kept;
                    } catch (Throwable ignore) {
                    }
                }
                if (removed > 0) log(className + "." + methodName + " 过滤广告 " + removed);
            }
        });
        return true;
    }

    public boolean hook(String className, String methodName, final Body body) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        XposedBridge.hookAllMethods(clz, methodName, new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) {
                try {
                    return body.run(param);
                } catch (Throwable t) {
                    log("body error: " + t);
                    return defaultFor(param);
                }
            }
        });
        return true;
    }

    public interface Body {
        Object run(XC_MethodHook.MethodHookParam param) throws Throwable;
    }

    public interface AfterBody {
        void run(XC_MethodHook.MethodHookParam param) throws Throwable;
    }

    public boolean setStatic(String className, String field, Object value) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) return false;
        try {
            XposedHelpers.setStaticObjectField(clz, field, value);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public Object getField(Object instance, String field) {
        try {
            return XposedHelpers.getObjectField(instance, field);
        } catch (Throwable t) {
            return null;
        }
    }

    public Object call(Object instance, String method, Object... args) {
        try {
            return XposedHelpers.callMethod(instance, method, args);
        } catch (Throwable t) {
            return null;
        }
    }

    private boolean isAdItem(Object item) {
        if (item == null) return false;
        String cn = item.getClass().getName();
        if (cn.endsWith("AdBean") || cn.endsWith("AdvertBean")) return true;
        for (String m : new String[]{"isDspAd", "isYoYoAd", "isAd", "isAdvert"}) {
            Object r = call(item, m);
            if (r instanceof Boolean && (Boolean) r) return true;
        }
        return false;
    }

    static Object defaultFor(XC_MethodHook.MethodHookParam param) {
        Class<?> rt = (param.method instanceof Method) ? ((Method) param.method).getReturnType() : null;
        if (rt == null || rt == void.class || !rt.isPrimitive()) return null;
        if (rt == boolean.class) return Boolean.FALSE;
        if (rt == int.class) return 0;
        if (rt == long.class) return 0L;
        if (rt == float.class) return 0f;
        if (rt == double.class) return 0d;
        if (rt == short.class) return (short) 0;
        if (rt == byte.class) return (byte) 0;
        if (rt == char.class) return (char) 0;
        return null;
    }

    private static Object coerce(Object value, XC_MethodHook.MethodHookParam param) {
        Class<?> rt = (param.method instanceof Method) ? ((Method) param.method).getReturnType() : null;
        if (rt == null || !rt.isPrimitive()) return value;
        if (rt == boolean.class) return value instanceof Boolean ? value : Boolean.FALSE;
        if (value instanceof Number) {
            Number n = (Number) value;
            if (rt == int.class) return n.intValue();
            if (rt == long.class) return n.longValue();
        }
        return value;
    }

    public void log(String msg) {
        Logger.log(msg);
    }
}
