package io.github.beforeg.a1ex.app.settings;

import java.util.List;

/**
 * 目录浏览结果，用于设置页里选数据目录 / 工作区。
 *
 * @param path 当前目录
 * @param parent 上级目录，已经在根目录时为 {@code null}
 * @param directories 子目录（按名字排序）
 */
public record DirectoryListing(String path, String parent, List<DirectoryEntry> directories) {

    /**
     * 一个子目录。
     *
     * @param name 目录名
     * @param path 完整路径
     */
    public record DirectoryEntry(String name, String path) {}
}
