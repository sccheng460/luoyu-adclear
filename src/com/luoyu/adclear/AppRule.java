package com.luoyu.adclear;

/**
 * 单个 App 的去广告规则集合。
 *
 * 加新 App 只需要：
 *   1) 新建一个实现本接口的类（参考 rules/LeiSuRule.java）
 *   2) 在 RuleRegistry 里注册一行
 * 不用改 Hook 主流程。
 */
public interface AppRule {

    /** 目标应用包名，如 com.leisu.sports */
    String packageName();

    /** 规则显示名，日志里用 */
    String displayName();

    /**
     * 在本进程执行 hook。
     *
     * @param ctx 当前进程的类加载器、进程名等信息
     */
    void apply(RuleContext ctx) throws Throwable;
}
