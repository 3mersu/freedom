package com.arend.freedom.tools.vpn.engine

/** Why a connection failed. The app turns each one into a sentence that says what to do. */
enum class Failure {
    /** The .ovpn file has a mistake or misses something. */
    BAD_FILE,
    /** The file asks for something this client doesn't do. */
    UNSUPPORTED,
    /** The server's name has no address. */
    NO_ADDRESS,
    /** Nothing came back: blocked port, server down, or a file that the server no longer accepts. */
    NO_ANSWER,
    /** The server stopped answering after the connection was up. */
    LOST,
    /** The connection broke below OpenVPN. */
    NETWORK,
    /** The TLS handshake failed, usually because the server refused the certificate. */
    TLS,
    /** The server's certificate isn't the one that the file expects. */
    SERVER_CERTIFICATE,
    /** Wrong user or password, or the server refused the account. */
    AUTH,
    /** The server told the client to leave or to start again. */
    SERVER_CLOSED,
    /** Android refused to create the VPN interface. */
    TUNNEL,
}

class VpnException(val failure: Failure, val detail: String = "", cause: Throwable? = null) :
    Exception("$failure${if (detail.isEmpty()) "" else ": $detail"}", cause) {
    /** Trying again can't help: the file, the account or the certificates have to change. */
    val permanent
        get() = when (failure) {
            Failure.BAD_FILE, Failure.UNSUPPORTED, Failure.SERVER_CERTIFICATE, Failure.AUTH, Failure.TUNNEL -> true
            else -> false
        }
}
