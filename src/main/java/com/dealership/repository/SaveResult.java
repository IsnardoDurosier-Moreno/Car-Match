package com.dealership.repository;

/**
 * What saving a car did. Saving a car twice is harmless: the second time nothing changes and it is reported as
 * already saved (owner, 2027-01-02).
 */
public enum SaveResult {
    SAVED,
    ALREADY_SAVED
}
