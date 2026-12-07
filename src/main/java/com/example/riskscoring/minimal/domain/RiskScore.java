package com.example.riskscoring.minimal.domain;

/**
 * The model's verdict for one loan application, as it is sent to the
 * "risk-scores" topic.
 *
 * @param applicationId the application this verdict belongs to
 * @param defaultProbability the network's estimate, from 0 to 1, that the loan
 * defaults
 * @param riskBand the group the probability falls into
 */
public record RiskScore(String applicationId, float defaultProbability, RiskBand riskBand) {
}