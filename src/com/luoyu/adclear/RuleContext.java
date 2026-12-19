package com.luoyu.adclear;

import java.lang.reflect.Executable;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import io.github.libxposed.api.XposedInterface;

/**
 * 规则执行上下文（libxposed 现代 API 102 版）。
 *
 * 对外保持旧版语义：block/forceReturn/after/hook/filterList 等，
 * 底层统一走 XposedInterface.hook(executable).intercept(...)。
 * intercept 里不调用 chain.proceed() 即替换原方法。
 */
public class RuleContext {

    public final XposedInterface xposed;
    public final ClassLoader classLoader;
    public final String packageName;
    public final String processName;

    RuleContext(XposedInterface xposed, ClassLoader cl, String pkg, String proc) {
        this.xposed = xposed;
        this.classLoader = cl;
        this.packageName = pkg;
        this.processName = proc;
    }

    /** 换一个 ClassLoader 的上下文（加固壳解密后 app 的 loader 才看得见真实类） */
    public RuleContext withClassLoader(ClassLoader cl) {
        return new RuleContext(xposed, cl, packageName, processName);
    }

    /** 旧版 MethodHookParam 的等价物，规则代码只依赖这个 */
    public static class Param {
        public Object thisObject;
        public Object[] args;
        public Executable method;
        private Object result;
        private boolean returnEarly;

        public Object getResult() {
            return result;
        }

        /** before 阶段调用：跳过原方法，直接返回该值 */
        public void setResult(Object value) {
            result = value;
            returnEarly = true;
        }
    }

    public interface Body {
        Object run(Param param) throws Throwable;
    }

    public interface AfterBody {
        void run(Param param) throws Throwable;
    }

    public interface BeforeBody {
        void run(Param param) throws Throwable;
    }

    private interface Interceptor {
        Object intercept(Param param, XposedInterface.Chain chain) throws Throwable;
    }

    // ------------------------------------------------------------- 类查找

    public Class<?> findClass(String name) throws ClassNotFoundException {
        try {
            return Class.forName(name, false, classLoader);
        } catch (ClassNotFoundException e) {
            if (classLoader != null) {
                return classLoader.loadClass(name);
            }
            throw e;
        }
    }

    public Class<?> findClassOrNull(String name) {
        try {
            return findClass(name);
        } catch (Throwable t) {
            return null;
        }
    }

    // ------------------------------------------------------------- hook 底层

    private boolean hookExecutable(final Executable exec, final Interceptor interceptor) {
        if (exec == null || xposed == null) return false;
        int mod = exec.getModifiers();
        if (Modifier.isAbstract(mod) || Modifier.isNative(mod)) return false;
        try {
            xposed.hook(exec)
                    .setExceptionMode(XposedInterface.ExceptionMode.PROTECTIVE)
                    .intercept(new XposedInterface.Hooker() {
                        @Override
                        public Object intercept(XposedInterface.Chain chain) throws Throwable {
                            Param param = new Param();
                            param.thisObject = chain.getThisObject();
                            List<Object> a = chain.getArgs();
                            param.args = a == null ? new Object[0]
                                    : a.toArray(new Object[a.size()]);
                            param.method = chain.getExecutable();
                            return interceptor.intercept(param, chain);
                        }
                    });
            return true;
        } catch (Throwable t) {
            log("hook 失败 " + exec + " : " + t);
            return false;
        }
    }

    /** 收集同名方法（子类优先，父类同签名跳过，避免重复触发） */
    private static List<Method> methodsNamed(Class<?> clz, String name) {
        List<Method> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Class<?> c = clz; c != null && c != Object.class; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!name.equals(m.getName())) continue;
                StringBuilder sig = new StringBuilder(name).append('(');
                for (Class<?> p : m.getParameterTypes()) sig.append(p.getName()).append(',');
                if (seen.add(sig.toString())) out.add(m);
            }
        }
        return out;
    }

    /** hookAllMethods 等价物：替换全部同名重载，返回是否至少装上一个 */
    public boolean hookAllReplace(Class<?> clz, String methodName, final Body body) {
        if (clz == null || clz.isInterface()) return false;
        boolean any = false;
        for (Method m : methodsNamed(clz, methodName)) {
            if (hookExecutable(m, new Interceptor() {
                @Override
                public Object intercept(Param param, XposedInterface.Chain chain) throws Throwable {
                    try {
                        return body.run(param);
                    } catch (Throwable t) {
                        log("body error: " + t);
                        return defaultFor(param);
                    }
                }
            })) any = true;
        }
        return any;
    }

    /** 替换单个指定方法 */
    public boolean hookMethod(Method m, final Body body) {
        return hookExecutable(m, new Interceptor() {
            @Override
            public Object intercept(Param param, XposedInterface.Chain chain) throws Throwable {
                try {
                    return body.run(param);
                } catch (Throwable t) {
                    log("body error: " + t);
                    return defaultFor(param);
                }
            }
        });
    }

    /** 全部同名重载的 after */
    public boolean hookAllAfter(Class<?> clz, String methodName, final AfterBody body) {
        if (clz == null || clz.isInterface()) return false;
        boolean any = false;
        for (Method m : methodsNamed(clz, methodName)) {
            if (hookExecutable(m, new Interceptor() {
                @Override
                public Object intercept(Param param, XposedInterface.Chain chain) throws Throwable {
                    Object result = chain.proceed(param.args);
                    param.result = result;
                    try {
                        body.run(param);
                    } catch (Throwable t) {
                        log("after body error: " + t);
                    }
                    return param.result;
                }
            })) any = true;
        }
        return any;
    }

    /** 全部构造函数的 after（配置对象构造后改字段用） */
    public boolean hookAllConstructorsAfter(Class<?> clz, final AfterBody body) {
        if (clz == null || clz.isInterface()) return false;
        boolean any = false;
        for (java.lang.reflect.Constructor<?> c : clz.getDeclaredConstructors()) {
            if (hookExecutable(c, new Interceptor() {
                @Override
                public Object intercept(Param param, XposedInterface.Chain chain) throws Throwable {
                    Object result = chain.proceed(param.args);
                    param.result = result;
                    try {
                        body.run(param);
                    } catch (Throwable t) {
                        log("ctor after body error: " + t);
                    }
                    return param.result;
                }
            })) any = true;
        }
        return any;
    }

    /** 全部同名重载的 before（可改 args，可 setResult 跳过原方法） */
    public boolean hookAllBefore(Class<?> clz, String methodName, final BeforeBody body) {
        if (clz == null || clz.isInterface()) return false;
        boolean any = false;
        for (Method m : methodsNamed(clz, methodName)) {
            if (hookExecutable(m, new Interceptor() {
                @Override
                public Object intercept(Param param, XposedInterface.Chain chain) throws Throwable {
                    try {
                        body.run(param);
                    } catch (Throwable t) {
                        log("before body error: " + t);
                    }
                    if (param.returnEarly) return param.result;
                    return chain.proceed(param.args);
                }
            })) any = true;
        }
        return any;
    }

    /** 精确签名 before（findAndHookMethod 等价物） */
    public boolean hookBeforeExact(String className, String methodName,
                                   Class<?>[] paramTypes, final BeforeBody body) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) return false;
        try {
            Method m = clz.getDeclaredMethod(methodName, paramTypes);
            return hookExecutable(m, new Interceptor() {
                @Override
                public Object intercept(Param param, XposedInterface.Chain chain) throws Throwable {
                    try {
                        body.run(param);
                    } catch (Throwable t) {
                        log("before body error: " + t);
                    }
                    if (param.returnEarly) return param.result;
                    return chain.proceed(param.args);
                }
            });
        } catch (Throwable t) {
            log("hookBeforeExact 失败 " + className + "." + methodName + " : " + t);
            return false;
        }
    }

    // ------------------------------------------------------------- 规则常用操作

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
        return hookAllReplace(clz, methodName, new Body() {
            @Override
            public Object run(Param param) {
                try {
                    log(className + "." + methodName + "() blocked");
                } catch (Throwable ignore) {
                }
                // 通知监听器加载失败，让开屏/聚合走正常失败分支，
                // 而不是干等超时或换一家广告网络继续出广告
                notifyLoadError(param);
                return defaultFor(param);
            }
        });
    }

    public boolean forceReturn(final String className, final String methodName, final Object value) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        return hookAllReplace(clz, methodName, new Body() {
            @Override
            public Object run(Param param) {
                log(className + "." + methodName + "() -> " + value);
                return coerce(value, param);
            }
        });
    }

    public boolean doNothing(String className, String methodName) {
        return block(className, methodName);
    }

    public boolean after(String className, String methodName, AfterBody body) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        return hookAllAfter(clz, methodName, body);
    }

    public boolean filterList(final String className, final String methodName) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        return hookAllBefore(clz, methodName, new BeforeBody() {
            @Override
            public void run(Param param) {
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
    }

    public boolean hook(String className, String methodName, Body body) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) {
            return false;
        }
        return hookAllReplace(clz, methodName, body);
    }

    // ------------------------------------------------------------- 反射工具

    public boolean setStatic(String className, String field, Object value) {
        Class<?> clz = findClassOrNull(className);
        if (clz == null) return false;
        try {
            Field f = findField(clz, field);
            f.setAccessible(true);
            f.set(null, value);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public Object getField(Object instance, String field) {
        try {
            Field f = findField(instance.getClass(), field);
            f.setAccessible(true);
            return f.get(instance);
        } catch (Throwable t) {
            return null;
        }
    }

    private static Field findField(Class<?> clz, String name) throws NoSuchFieldException {
        for (Class<?> c = clz; c != null; c = c.getSuperclass()) {
            try {
                return c.getDeclaredField(name);
            } catch (NoSuchFieldException ignore) {
            }
        }
        throw new NoSuchFieldException(name);
    }

    /** 反射调用（按参数个数与类型匹配） */
    public Object call(Object instance, String method, Object... args) {
        if (instance == null) return null;
        if (args == null) args = new Object[0];
        Method best = null;
        for (Class<?> c = instance.getClass(); c != null; c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                if (!method.equals(m.getName())) continue;
                Class<?>[] pt = m.getParameterTypes();
                if (pt.length != args.length) continue;
                boolean ok = true;
                for (int i = 0; i < pt.length; i++) {
                    if (!typeMatches(pt[i], args[i])) { ok = false; break; }
                }
                if (ok) { best = m; break; }
            }
            if (best != null) break;
        }
        if (best == null) return null;
        try {
            best.setAccessible(true);
            return best.invoke(instance, args);
        } catch (InvocationTargetException e) {
            return null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static boolean typeMatches(Class<?> type, Object arg) {
        if (arg == null) return !type.isPrimitive();
        if (type.isInstance(arg)) return true;
        if (!type.isPrimitive()) return false;
        Class<?> boxed = box(type);
        return boxed != null && boxed.isInstance(arg);
    }

    private static Class<?> box(Class<?> t) {
        if (t == int.class) return Integer.class;
        if (t == long.class) return Long.class;
        if (t == boolean.class) return Boolean.class;
        if (t == float.class) return Float.class;
        if (t == double.class) return Double.class;
        if (t == short.class) return Short.class;
        if (t == byte.class) return Byte.class;
        if (t == char.class) return Character.class;
        return null;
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

    /**
     * 在被拦方法的参数里找广告监听器，回调其失败方法（签名匹配才调）。
     * 参数里没有时再扫 thisObject 的监听器字段——倍孜等 SDK 的
     * loadAd() 无参，监听器经 setAdListener 存在字段里。
     */
    public boolean notifyLoadError(Param param) {
        if (param.args != null) {
            for (Object arg : param.args) {
                if (arg != null && invokeLoadError(arg)) {
                    log("失败回调已触发（参数监听器 "
                            + arg.getClass().getName() + "）");
                    return true;
                }
            }
        }
        Object self = param.thisObject;
        if (self == null) return false;
        // 一层字段 + 一层嵌套 delegate 字段：WindMill 等聚合 SDK 把
        // 监听器存在内部 delegate 里，只扫一层会漏（懂球帝白屏教训）
        java.util.List<Object> level = new ArrayList<>();
        level.add(self);
        for (int depth = 0; depth < 2; depth++) {
            java.util.List<Object> next = new ArrayList<>();
            for (Object obj : level) {
                for (Class<?> c = obj.getClass(); c != null && c != Object.class;
                     c = c.getSuperclass()) {
                    for (Field f : c.getDeclaredFields()) {
                        if (Modifier.isStatic(f.getModifiers())) continue;
                        try {
                            f.setAccessible(true);
                            Object v = unwrap(f.get(obj));
                            if (v == null || v == self) continue;
                            if (isListenerLike(v) && invokeLoadError(v)) {
                                log("失败回调已触发（字段监听器 "
                                        + v.getClass().getName() + "）");
                                return true;
                            }
                            if (depth == 0 && isDelegateLike(v)) next.add(v);
                        } catch (Throwable ignore) {
                        }
                    }
                }
            }
            level = next;
        }
        log("失败回调未找到监听器（" + self.getClass().getName() + "）");
        return false;
    }

    private static Object unwrap(Object v) {
        if (v instanceof java.lang.ref.Reference) {
            return ((java.lang.ref.Reference<?>) v).get();
        }
        return v;
    }

    /** SDK 内部 delegate/loader 对象（值得再往里扫一层找监听器） */
    private static boolean isDelegateLike(Object v) {
        String n = v.getClass().getName();
        return n.startsWith("com.windmill") || n.startsWith("com.bytedance")
                || n.startsWith("com.qq.e") || n.startsWith("com.anythink")
                || n.contains("Delegate") || n.contains("Loader")
                || n.contains("Manager");
    }

    /** 对指定监听器按名字优先级触发失败回调（WindMill 开屏专用） */
    public boolean invokeFailCallback(Object listener, String... names) {
        return listener != null && invokeLoadError(listener, names);
    }

    /** 类/父类/接口名带 Listener 才当广告监听器，避免误调业务对象 */
    private static boolean isListenerLike(Object v) {
        for (Class<?> c = v.getClass(); c != null && c != Object.class;
             c = c.getSuperclass()) {
            if (c.getName().contains("Listener")) return true;
            for (Class<?> i : c.getInterfaces()) {
                if (i.getName().contains("Listener")) return true;
            }
        }
        return false;
    }

    private static boolean invokeLoadError(Object listener) {
        // 具体名字优先于通用 onError，避免误打到无关监听器把回调耗掉
        return invokeLoadError(listener,
                "onSplashAdFailToLoad", "onSplashAdFailToPresent",
                "onInterstitialAdFailToLoad", "onInterstitialAdFailToPresent",
                "onNativeAdLoadFail", "onBannerAdFailToLoad", "onAdFailToLoad",
                "onSplashAdLoadFail", "onAdFailedToLoad", "onAdLoadFailed",
                "onAdLoadFail", "onLoadFail", "onLoadFailed", "onLoadFailure",
                "onAdRenderFail", "onRenderFail",
                "onAdError", "onAdFailed", "onFailed", "onError");
    }

    private static boolean invokeLoadError(Object listener, String... names) {
        // 按名字优先级逐个找；declared 方法走父类链 + setAccessible，
        // 匿名/包级私有监听器类 getMethods+invoke 会 IllegalAccess
        // 被吞掉（懂球帝白屏教训）
        java.util.List<Method> all = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (Class<?> c = listener.getClass(); c != null && c != Object.class;
             c = c.getSuperclass()) {
            for (Method m : c.getDeclaredMethods()) {
                StringBuilder sig = new StringBuilder(m.getName()).append('(');
                for (Class<?> p : m.getParameterTypes()) {
                    sig.append(p.getName()).append(',');
                }
                if (seen.add(sig.toString())) all.add(m);
            }
        }
        for (String name : names) {
            for (Method m : all) {
                if (!name.equals(m.getName())) continue;
                if (tryInvokeFail(listener, m)) return true;
            }
        }
        return false;
    }

    private static boolean tryInvokeFail(Object listener, Method m) {
            Class<?>[] pt = m.getParameterTypes();
            try {
                m.setAccessible(true);
                if (pt.length == 2 && pt[0] == int.class && pt[1] == String.class) {
                    m.invoke(listener, 0, "blocked by AdPass");
                    return true;
                }
                if (pt.length == 1 && pt[0] == String.class) {
                    m.invoke(listener, "blocked by AdPass");
                    return true;
                }
                if (pt.length == 1 && pt[0] == int.class) {
                    m.invoke(listener, 0);
                    return true;
                }
                if (pt.length == 0) {
                    m.invoke(listener);
                    return true;
                }
                // 美数 onAdError(AdErrorInfo) / UBIX onAdLoadFailed(AdError)：
                // 自定义错误类型传 null（菜鸟侧实现均 @Nullable 判空）
                if (pt.length == 1 && !pt[0].isPrimitive()) {
                    m.invoke(listener, new Object[]{null});
                    return true;
                }
                // WindMill onSplashAdFailToLoad(WindMillError, String)：
                // 错误对象尽量构造实例（应用可能解引用），构造不了传 null
                if (pt.length == 2 && !pt[0].isPrimitive()
                        && pt[1] == String.class) {
                    m.invoke(listener, makeError(pt[0]), "blocked by AdPass");
                    return true;
                }
                if (pt.length == 2 && pt[0] == String.class
                        && !pt[1].isPrimitive()) {
                    m.invoke(listener, "blocked by AdPass", makeError(pt[1]));
                    return true;
                }
            } catch (Throwable ignore) {
            }
        return false;
    }

    /** 反射构造 SDK 错误对象（WindMillError 等），常见构造签名逐个试 */
    private static Object makeError(Class<?> type) {
        if (type == String.class) return "blocked by AdPass";
        Object[][] tries = {
                {new Class<?>[]{int.class, String.class}, new Object[]{0, "blocked by AdPass"}},
                {new Class<?>[]{String.class, int.class}, new Object[]{"blocked by AdPass", 0}},
                {new Class<?>[]{String.class}, new Object[]{"blocked by AdPass"}},
                {new Class<?>[]{int.class}, new Object[]{0}},
                {new Class<?>[]{}, new Object[]{}},
        };
        for (Object[] t : tries) {
            try {
                java.lang.reflect.Constructor<?> c =
                        type.getDeclaredConstructor((Class<?>[]) t[0]);
                c.setAccessible(true);
                return c.newInstance((Object[]) t[1]);
            } catch (Throwable ignore) {
            }
        }
        return null;
    }

    static Object defaultFor(Param param) {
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

    private static Object coerce(Object value, Param param) {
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
