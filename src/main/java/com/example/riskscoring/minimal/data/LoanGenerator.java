package com.example.riskscoring.minimal.data;

import com.example.riskscoring.minimal.domain.LabeledLoan;
import com.example.riskscoring.minimal.domain.LoanApplication;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Generates random loan applications with their outcomes. A hidden rule gives
 * every application a probability of default, and a random draw with that
 * probability decides whether it defaulted. About 10% of the loans default.
 */
public class LoanGenerator {

    /**
     * Shifts every probability of the hidden rule, chosen so that about 10% of
     * the loans default.
     */
    static final double BASE_RISK = -3.75;

    /**
     * The usual annual income in EUR: half of the applicants earn less, half
     * earn more.
     */
    static final double MEDIAN_INCOME = 42_000;

    /**
     * The repayment periods an applicant can choose, in months.
     */
    static final int[] TERMS = {12, 24, 36, 48, 60};

    private final Random random;
    private long counter = 0;

    /**
     * The same seed always produces the same loans.
     */
    public LoanGenerator(long seed) {
        this.random = new Random(seed);
    }

    /**
     * One random application with its outcome.
     */
    public LabeledLoan next() {
        LoanApplication application = randomApplication();
        boolean defaulted = chance(defaultProbability(application));
        return new LabeledLoan(application, defaulted);
    }

    /**
     * Many loans at once, for training and testing.
     */
    public List<LabeledLoan> generate(int count) {
        List<LabeledLoan> loans = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            loans.add(next());
        }
        return loans;
    }

    /**
     * A random, plausible application.
     */
    private LoanApplication randomApplication() {
        double income = round(limit(MEDIAN_INCOME * Math.exp(0.5 * random.nextGaussian()), 12_000, 250_000), 100);
        int employmentYears = (int) limit(-6 * Math.log(1 - random.nextDouble()), 0, 40);
        int creditHistoryYears = (int) limit(Math.round(employmentYears + 2 + 3 * random.nextGaussian()), 0, 40);
        double creditUtilization = decimals(Math.pow(random.nextDouble(), 1.3), 2);
        return new LoanApplication(
                nextId(),
                income,                                                                              // annualIncome: mostly near the median, a few much higher
                limit(round(income * (0.05 + 0.45 * Math.pow(random.nextDouble(), 1.2)), 100), 1_000, 60_000), // loanAmount: 5% to 50% of the income
                TERMS[random.nextInt(TERMS.length)],                                                 // loanTermMonths
                decimals(0.02 + 0.5 * Math.pow(random.nextDouble(), 1.4), 3),                        // debtToIncome: mostly low
                creditUtilization,                                                                   // creditUtilization: mostly low
                creditHistoryYears,                                                                  // creditHistoryYears: starts a little before the current job
                employmentYears,                                                                     // employmentYears: often a few years, sometimes many
                Math.min(poisson(0.15 + 1.2 * creditUtilization * creditUtilization), 12)            // latePaymentsLast2Years: more with high utilization
        );
    }

    /**
     * The hidden rule: the probability that this application defaults. The
     * network never sees it, only applications and their outcomes. The rule is
     * invented for this example and is not derived from real lending data.
     */
    public double defaultProbability(LoanApplication a) {
        double risk = BASE_RISK
                + 2.0 * a.debtToIncome()
                + 3.0 * Math.max(0, a.debtToIncome() - 0.40)                                    // a debt burden above 40% weighs extra
                + 1.5 * a.creditUtilization()
                + 0.45 * Math.min(a.latePaymentsLast2Years(), 6)
                + (a.creditUtilization() > 0.8 && a.latePaymentsLast2Years() >= 2 ? 0.8 : 0)     // both together
                + 1.4 * a.loanAmount() / a.annualIncome()
                + 0.10 * (a.loanTermMonths() - 36) / 12.0                                         // a longer term adds risk
                - 0.05 * Math.min(a.creditHistoryYears(), 20)
                - 0.04 * Math.min(a.employmentYears(), 15)
                - 0.40 * Math.log(a.annualIncome() / MEDIAN_INCOME);                              // a higher income lowers risk
        // the logistic function turns any number into a probability between 0 and 1
        return 1 / (1 + Math.exp(-risk));
    }

    private String nextId() {
        counter++;
        return "loan-" + counter;
    }

    /**
     * True with the given probability, for example 0.3 gives true in 30% of
     * cases.
     */
    private boolean chance(double probability) {
        return random.nextDouble() < probability;
    }

    /**
     * A random whole number around the given average, small averages give
     * mostly 0 or 1.
     */
    private int poisson(double average) {
        double limit = Math.exp(-average);
        double product = random.nextDouble();
        int count = 0;
        while (product > limit) {
            product *= random.nextDouble();
            count++;
        }
        return count;
    }

    /**
     * Keeps a value between min and max.
     */
    private static double limit(double value, double min, double max) {
        return Math.max(min, Math.min(value, max));
    }

    /**
     * Rounds to a whole multiple of step, for example to the nearest 100 EUR.
     */
    private static double round(double value, double step) {
        return Math.round(value / step) * step;
    }

    /**
     * Rounds to a number of decimal places, for example 0.237.
     */
    private static double decimals(double value, int places) {
        double factor = Math.pow(10, places);
        return Math.round(value * factor) / factor;
    }
}