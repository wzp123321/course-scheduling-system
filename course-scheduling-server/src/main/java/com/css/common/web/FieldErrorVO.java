package com.css.common.web;

/**
 * 字段级校验错误：{ field, message }。
 */
public record FieldErrorVO(String field, String message) {
}
