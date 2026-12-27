package com.discord.socialsdk.rpc;

// One live connection to the Discord app's local Rich Presence service.
interface IDiscordRpcConnection {
    void sendFrame(String frame);
    void disconnect();
}
