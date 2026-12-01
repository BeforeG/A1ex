package io.github.beforeg.a1ex.core.tool;

/** 工具的风险等级，权限策略据此决定「直接执行 / 需要确认 / 拒绝」。 */
public enum ToolRisk {

    /** 只读：列目录、读文件、查时间、抓网页。 */
    READ,

    /** 写：创建、覆盖、追加文件。 */
    WRITE,

    /** 删除类操作。 */
    DELETE
}
