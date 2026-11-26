package com.ticketing.dto;

public class APIResponse<T> {

    private boolean success;
    private String message;
    private T data;

    public APIResponse() {
    }

    public APIResponse(boolean success, String message, T data) {
        this.success = success;
        this.message = message;
        this.data = data;
    }

    public boolean isSuccess() {
        return success;
    }

    public void setSuccess(boolean success) {
        this.success = success;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public T getData() {
        return data;
    }

    public void setData(T data) {
        this.data = data;
    }

    public static <T> APIResponse<T> ok(String message, T data) {
        return new APIResponse<T>(true, message, data);
    }

    public static <T> APIResponse<T> fail(String message) {
        return new APIResponse<T>(false, message, null);
    }
}