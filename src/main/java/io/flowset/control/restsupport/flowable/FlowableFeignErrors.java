/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.restsupport.flowable;

import feign.FeignException;
import io.flowset.control.exception.RemoteProcessEngineException;
import org.apache.commons.lang3.StringUtils;

/**
 * Recognizes HTTP outcomes on exceptions produced by {@link FlowableFeignErrorDecoder} and raw Feign transport errors.
 */
public final class FlowableFeignErrors {

    private FlowableFeignErrors() {
    }

    public static boolean isNotFound(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof FeignException feignException && feignException.status() == 404) {
                return true;
            }
            if (current instanceof RemoteProcessEngineException remoteException) {
                if (remoteException.getHttpStatus() == 404) {
                    return true;
                }
                if (StringUtils.equalsIgnoreCase(remoteException.getEngineExceptionType(), "Not found")
                        || StringUtils.containsIgnoreCase(remoteException.getResponseMessage(), "Could not find")) {
                    return true;
                }
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }

    public static boolean isConflict(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof FeignException feignException && feignException.status() == 409) {
                return true;
            }
            if (current instanceof RemoteProcessEngineException remoteException) {
                if (remoteException.getHttpStatus() == 409) {
                    return true;
                }
                if (StringUtils.containsIgnoreCase(remoteException.getEngineExceptionType(), "Conflict")) {
                    return true;
                }
                if (isVariableAlreadyPresent(remoteException)) {
                    return true;
                }
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }

    public static boolean isVariableAlreadyPresent(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (containsVariableAlreadyPresentMessage(current.getMessage())) {
                return true;
            }
            if (current instanceof RemoteProcessEngineException remoteException
                    && (containsVariableAlreadyPresentMessage(remoteException.getResponseMessage())
                    || containsVariableAlreadyPresentMessage(remoteException.getEngineExceptionMessage()))) {
                return true;
            }
            Throwable cause = current.getCause();
            if (cause == current) {
                break;
            }
            current = cause;
        }
        return false;
    }

    private static boolean containsVariableAlreadyPresentMessage(String message) {
        return StringUtils.containsIgnoreCase(message, "is already present on execution");
    }
}