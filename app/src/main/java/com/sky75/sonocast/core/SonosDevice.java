package com.sky75.sonocast.core;

public final class SonosDevice {
    public final String host;
    public final String roomName;
    public final String model;
    public final String uuid;

    public SonosDevice(String host, String roomName, String model, String uuid) {
        this.host = host;
        this.roomName = roomName;
        this.model = model;
        this.uuid = uuid;
    }

    public String label() {
        String name = roomName == null || roomName.isEmpty() ? host : roomName;
        return model == null || model.isEmpty() ? name : name + "  ·  " + model;
    }

    @Override public String toString() { return label() + " (" + host + ")"; }
}
