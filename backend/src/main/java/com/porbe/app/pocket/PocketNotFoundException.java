package com.porbe.app.pocket;

/** El bolsillo solicitado no existe en el portafolio. */
public class PocketNotFoundException extends RuntimeException {

    public PocketNotFoundException(String message) {
        super(message);
    }
}
