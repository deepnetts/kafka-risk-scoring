package com.example.riskscoring.minimal.domain;

/**
 * One loan application, as it arrives on the "loan-applications" topic. The
 * fields use wrapper types, so a field missing in the JSON becomes null
 * instead of a silent 0.
 *
 * @param applicationId the ID of this application
 * @param annualIncome gross annual income in EUR
 * @param loanAmount requested loan amount in EUR
 * @param loanTermMonths requested repayment period in months
 * @param debtToIncome existing monthly debt payments divided by monthly
 * income, 0 to 1
 * @param creditUtilization used share of the applicant's credit card and
 * overdraft limits, 0 to 1
 * @param creditHistoryYears years since the first credit account; 0 for no
 * credit history
 * @param employmentYears years with the current employer or in the current
 * business
 * @param latePaymentsLast2Years payments 30 or more days late in the previous
 * 24 months
 */
public record LoanApplication(
        String applicationId,
        Double annualIncome,
        Double loanAmount,
        Integer loanTermMonths,
        Double debtToIncome,
        Double creditUtilization,
        Integer creditHistoryYears,
        Integer employmentYears,
        Integer latePaymentsLast2Years) {

    /**
     * Returns true when at least one field is missing, so the model cannot
     * score this application.
     */
    public boolean hasMissingFields() {
        return applicationId == null
                || annualIncome == null
                || loanAmount == null
                || loanTermMonths == null
                || debtToIncome == null
                || creditUtilization == null
                || creditHistoryYears == null
                || employmentYears == null
                || latePaymentsLast2Years == null;
    }

    /**
     * Returns true when a value is out of range, so a score for it would mean
     * nothing. Call it only after hasMissingFields() has returned false.
     */
    public boolean hasInvalidValues() {
        return annualIncome <= 0
                || loanAmount <= 0
                || loanTermMonths < 1 || loanTermMonths > 120
                || debtToIncome < 0 || debtToIncome > 1
                || creditUtilization < 0 || creditUtilization > 1
                || creditHistoryYears < 0 || creditHistoryYears > 60
                || employmentYears < 0 || employmentYears > 60
                || latePaymentsLast2Years < 0 || latePaymentsLast2Years > 24;
    }
}