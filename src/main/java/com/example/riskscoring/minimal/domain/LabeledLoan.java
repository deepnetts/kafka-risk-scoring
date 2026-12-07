package com.example.riskscoring.minimal.domain;

/**
 * A loan application with its known outcome, used to train and evaluate the
 * model.
 */
public record LabeledLoan(LoanApplication application, boolean defaulted) {
}