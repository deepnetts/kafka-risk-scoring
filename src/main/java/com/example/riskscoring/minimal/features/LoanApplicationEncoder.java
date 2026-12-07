package com.example.riskscoring.minimal.features;

import com.example.riskscoring.minimal.domain.LoanApplication;
import deepnetts.tensor.Tensor1D;
import java.util.List;

/**
 * Turns a loan application into the eight inputs of the risk network, in the
 * order of FEATURE_NAMES. The income and the loan amount use a log scale, so
 * very large values stay in a range the network has seen.
 */
public class LoanApplicationEncoder implements TensorEncoder<LoanApplication, Tensor1D> {

    /**
     * The network's inputs, in tensor order.
     */
    public static final List<String> FEATURE_NAMES = List.of("logAnnualIncome", "logLoanAmount", "loanTermMonths",
            "debtToIncome", "creditUtilization", "creditHistoryYears", "employmentYears", "latePaymentsLast2Years");

    @Override
    public Tensor1D encodeToTensor(LoanApplication a) {
        return new Tensor1D(
                log(a.annualIncome()),
                log(a.loanAmount()),
                a.loanTermMonths(),
                a.debtToIncome().floatValue(),
                a.creditUtilization().floatValue(),
                a.creditHistoryYears(),
                a.employmentYears(),
                a.latePaymentsLast2Years());
    }

    /**
     * log(1 + value): grows slowly, so 20,000 EUR and 200,000 EUR end up close
     * enough for the network.
     */
    private static float log(double value) {
        return (float) Math.log1p(value);
    }
}