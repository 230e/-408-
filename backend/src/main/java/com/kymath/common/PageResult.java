package com.kymath.common;

import lombok.Data;

import java.util.List;

/**
 * 统一分页体，契约见 docs/02-API文档.md §2.2。
 */
@Data
public class PageResult<T> {

    private List<T> list;
    private long total;
    private long page;
    private long size;
    private long pages;

    public static <T> PageResult<T> of(List<T> list, long total, long page, long size) {
        PageResult<T> p = new PageResult<>();
        p.list = list;
        p.total = total;
        p.page = page;
        p.size = size;
        p.pages = size <= 0 ? 0 : (total + size - 1) / size;
        return p;
    }
}
