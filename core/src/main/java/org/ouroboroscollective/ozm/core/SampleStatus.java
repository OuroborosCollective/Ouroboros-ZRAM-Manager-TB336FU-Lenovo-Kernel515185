package org.ouroboroscollective.ozm.core;

/** Shared status vocabulary. Error states never carry a replacement measurement. */
public enum SampleStatus {
    OK, EMPTY, DENIED, NOT_FOUND, TIMEOUT, OVERSIZE, INVALID, IO_ERROR,
    UNAUTHORIZED, OFFLINE, COMMAND_ERROR, INCOMPLETE
}
