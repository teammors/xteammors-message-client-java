package com.xteammors.client.observer;

public interface XMessageObserver {

    public void onIMMessage(String message);

    public void onIMError(String message);

}
