package io.github.ffetih.ftgo.notification;

import java.util.UUID;

/** The mail is saved, and can now go out. */
record SendRequested(UUID mailId) {
}
