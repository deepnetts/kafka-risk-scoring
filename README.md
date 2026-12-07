# Real-Time Credit Risk Scoring with Kafka and Deep Netts

**Estimate the default risk of every loan application as it streams in, entirely in Java.**

A lender receives loan applications all day. For each one it wants a number before anyone looks at the file: how
likely is this loan to default? That number decides which applications go through quickly, which need a closer
review and which are probably too risky.

This example streams loan applications through Apache Kafka and lets a Deep Netts neural network estimate a
**default probability** for each one. The service then places the application in a **risk band**: LOW, MEDIUM or
HIGH. The model runs inside the Java service that consumes the stream: no Python, no separate model server, no network
call per prediction.

- **Java-native inference:** the trained model is loaded once and reused for every application.
- **Event-driven:** a producer and a scoring service are independent applications that communicate through Kafka.
- **Small, fast and measured:** an 11.5 KB model that scores an application in about 1.4 microseconds and closes
  91 % of the gap between a hand-written rule and the best possible score (see [Results](#results)).
- **Readable end to end:** about 800 lines of plain Java, from synthetic data and training to the streaming service.

## A probability, then a band

<p align="center">
  <img src="docs/images/risk-bands.svg" width="640" alt="Default probabilities of 1, 16 and 85 percent fall into the LOW, MEDIUM and HIGH risk bands, with limits at 0.10 and 0.25">
</p>

The answer has two parts with different owners:

- The **network** estimates the default probability. It learns it from past applications and their outcomes.
- The **business** decides where the bands start. In this example an application is MEDIUM risk from a probability
  of 0.10 and HIGH risk from 0.25. These are example values, not a regulatory or industry standard.

Because the limits are plain constants in `RiskModel`, they can change without retraining the network. What to do with
an application in each band, such as approve, review or decline, is a credit policy decision that this example leaves
to the applications reading the `risk-scores` topic.

## How it works

<p align="center">
  <img src="docs/images/architecture.svg" width="500" alt="Loan Producer, loan-applications topic, Risk Scoring Service with the Deep Netts model, risk-scores topic, console consumer">
</p>

1. The **Loan Producer** generates synthetic loan applications and publishes them to the `loan-applications` topic.
2. The **Risk Scoring Service** consumes each application, validates it, encodes it as a tensor and asks the Deep
   Netts model for a default probability, which it then places in a risk band.
3. The score is published to the `risk-scores` topic, where another application or a console consumer can read it.

Kafka buffers the applications between the two programs. The scoring service processes them one by one with a
single model instance.

## Prerequisites

- JDK 25
- Maven
- Apache Kafka 4.3.2, with Docker or as a local installation
- Docker with Docker Compose, only for the Docker setup
- A Java IDE such as NetBeans (optional)

The example uses Deep Netts 4.0.5 and the Kafka Java client 4.3.2. Maven manages the Java dependencies.

## Quick start

Open a terminal in the project directory (the directory with `pom.xml` and `risk-model.dnet`) and compile:

```bash
mvn clean compile
```

### 1. Start Kafka

Choose **one** of the options. Both expose Kafka at `localhost:9092`, so the Java applications need no changes.

#### Option A: Docker

```bash
docker compose up -d
docker compose ps
```

If Docker reports that the container name `kafka` is already in use, for example by another Deep Netts Kafka example,
start that container instead with `docker start kafka`. It is the same broker on the same port.

#### Option B: Local Kafka installation

Download the Kafka 4.3.2 binary distribution (`kafka_2.13-4.3.2.tgz`) from the
[Apache Kafka downloads page](https://kafka.apache.org/downloads/), extract it and open a terminal in the extracted
directory.

**Windows (PowerShell).** On the first run only, initialize the storage:

```powershell
.\bin\windows\kafka-storage.bat random-uuid
.\bin\windows\kafka-storage.bat format --standalone -t YOUR_CLUSTER_ID -c .\config\server.properties
```

Replace `YOUR_CLUSTER_ID` with the UUID printed by the first command. Then start Kafka and keep the terminal open:

```powershell
$env:KAFKA_HEAP_OPTS="-Xms512M -Xmx1G"
.\bin\windows\kafka-server-start.bat .\config\server.properties
```

**Linux / macOS**

```bash
KAFKA_CLUSTER_ID="$(bin/kafka-storage.sh random-uuid)"
bin/kafka-storage.sh format --standalone -t "$KAFKA_CLUSTER_ID" -c config/server.properties
bin/kafka-server-start.sh config/server.properties
```

On later starts, skip the storage formatting. See the [Kafka quickstart](https://kafka.apache.org/43/getting-started/quickstart/)
for details.

### 2. Topics

| Topic | Content |
| --- | --- |
| `loan-applications` | Incoming loan applications |
| `risk-scores` | The default probability and risk band of each application |

Kafka creates both topics automatically on first use. One partition per topic is enough for this example.

### 3. The model

The repository includes a trained model, `risk-model.dnet`, so you can skip training.

To train and evaluate a new model, run `RiskModelTrainer` from the project directory. It generates 10,000 synthetic
loan applications with their outcomes, trains the network on 75 % of them, saves the model and evaluates it on the
other 25 %. Training takes about two seconds.

```bash
mvn compile exec:java -Dexec.mainClass=com.example.riskscoring.minimal.model.RiskModelTrainer
```

### 4. Run the applications

Start the two applications in this order, each in its own terminal or as **Run File** (`Shift+F6`) in NetBeans:

| Order | Main class | What it does |
| --- | --- | --- |
| 1 | `scoring.RiskScoringService` | Loads the model and waits for applications |
| 2 | `producer.LoanProducer` | Sends an application every 0.1 to 1 second |

```bash
mvn compile exec:java -Dexec.mainClass=com.example.riskscoring.minimal.scoring.RiskScoringService
```

```bash
mvn compile exec:java -Dexec.mainClass=com.example.riskscoring.minimal.producer.LoanProducer
```

The working directory must be the project directory, so the service finds `risk-model.dnet`. The service logs every
score:

```text
INFO: loan-1 (partition 0, offset 0): default probability 0.1735, MEDIUM risk, scored in 3606 microseconds
INFO: loan-2 (partition 0, offset 1): default probability 0.0895, LOW risk, scored in 70 microseconds
INFO: loan-3 (partition 0, offset 2): default probability 0.0304, LOW risk, scored in 66 microseconds
```

The producer marks the applications that the generator decided would default (`<- generated as default`). The scoring
service never sees this outcome. In the run above, `loan-3` was scored at 3 % and still defaulted. A default is a
random event, so many HIGH risk applications are repaid and some LOW risk applications default: the probability
describes a group of similar applications, not a certainty about one.

On a new Kafka broker, the service may log a few `NotCoordinatorException` messages while it joins its consumer group.
They stop after a few seconds and need no action. On the first run, the service also logs one
`UNKNOWN_TOPIC_OR_PARTITION` warning for `risk-scores`: Kafka creates the topic when the first score is sent, and the
producer retries automatically, so no score is lost.

### 5. Read the scores

In another terminal, start a console consumer on `risk-scores`:

```bash
docker exec -it kafka /opt/kafka/bin/kafka-console-consumer.sh --bootstrap-server localhost:9092 --topic risk-scores --from-beginning
```

For a local installation, run `bin/kafka-console-consumer.sh` (Linux/macOS) or `.\bin\windows\kafka-console-consumer.bat`
(Windows) with the same arguments from the Kafka directory.

```json
{"applicationId":"loan-1","defaultProbability":0.17354877,"riskBand":"MEDIUM"}
{"applicationId":"loan-2","defaultProbability":0.08948109,"riskBand":"LOW"}
{"applicationId":"loan-3","defaultProbability":0.030433035,"riskBand":"LOW"}
```

Each score contains the application ID, the network's estimate from 0 to 1 that the loan defaults, and the risk band
that estimate falls into.

### 6. Send your own application

While the scoring service is running, open a console producer and type an application as one line of JSON:

```bash
docker exec -it kafka /opt/kafka/bin/kafka-console-producer.sh --bootstrap-server localhost:9092 --topic loan-applications
```

```json
{"applicationId":"my-1","annualIncome":55000,"loanAmount":8000,"loanTermMonths":24,"debtToIncome":0.10,"creditUtilization":0.20,"creditHistoryYears":12,"employmentYears":8,"latePaymentsLast2Years":0}
```

A stable applicant with a small loan lands in the LOW band. Send it again with `"creditUtilization":0.85` and
`"latePaymentsLast2Years":2` and it moves to MEDIUM. A smaller income, a larger and longer loan, a high debt burden and
several late payments put an application in HIGH:

```json
{"applicationId":"my-2","annualIncome":30000,"loanAmount":14000,"loanTermMonths":60,"debtToIncome":0.45,"creditUtilization":0.90,"creditHistoryYears":3,"employmentYears":1,"latePaymentsLast2Years":3}
```

Messages the model cannot score are logged and skipped, and the service keeps running:

| Message | Log |
| --- | --- |
| Not valid JSON, or an unknown field | `skipping unreadable message` |
| A field is missing | `skipping incomplete application` |
| A value out of range, for example `debtToIncome` above 1 | `skipping invalid application` |

### 7. Stop the demo

Stop the producer, then the scoring service and the console consumer. For Docker, run `docker compose stop`; for a
local installation, stop the broker with `Ctrl+C`. Restarting the scoring service with the same consumer group
(`risk-scoring-service`) continues from the last committed position.

## The model

<p align="center">
  <img src="docs/images/neural-network.svg" width="560" alt="Feedforward network with eight inputs, sixteen Tanh hidden neurons and two Softmax outputs, repaid and defaulted">
</p>

A feedforward network with two outputs, repaid and defaulted, that add up to 1. The defaulted output is the default
probability.

| Parameter | Value |
| --- | --- |
| Inputs | `log(1 + annualIncome)`, `log(1 + loanAmount)`, `loanTermMonths`, `debtToIncome`, `creditUtilization`, `creditHistoryYears`, `employmentYears`, `latePaymentsLast2Years` |
| Layers | 8 → 16 (Tanh) → 2 (Softmax) |
| Data | 10,000 synthetic loan applications, about 10 % defaulted, 75 % training / 25 % test |
| Scaling | `Standardizer` fitted on the training data, saved with the model |
| Loss / optimizer | Cross-entropy / Adam, learning rate 0.001 |
| Epochs | 30 |
| Risk bands | LOW below 0.10, MEDIUM from 0.10, HIGH from 0.25 |

The hidden layer uses Tanh rather than ReLU. Tanh changes smoothly, which suits a risk that should rise gradually with
a higher debt burden or more late payments rather than jump at a threshold.

Each training application comes with its outcome. The outcome is drawn at random from a probability given by a hidden
rule in `LoanGenerator`: a higher debt burden, high credit card use, late payments, a large loan relative to the income
and a long term raise the risk; a long credit history, a long employment and a higher income lower it. The network
never sees the rule, only the eight inputs and whether the loan defaulted.

### Results

`RiskModelTrainer` evaluates the saved model on the 2,500 test applications it has never seen. For each risk band it
compares the average predicted probability with the share of loans that really defaulted:

| Risk band | Probability | Loans | Predicted defaults | Actual defaults |
| --- | --- | ---: | ---: | ---: |
| LOW | below 0.10 | 1,775 | 4.7 % | 5.4 % |
| MEDIUM | 0.10 to 0.25 | 512 | 15.0 % | 13.7 % |
| HIGH | 0.25 and above | 213 | 42.1 % | 40.4 % |

It then compares how well three strategies rank the test loans, measured with ROC AUC: pick one defaulted and one
repaid loan at random, and count how often the defaulted one gets the higher score. 0.5 is guessing.

| Strategy | ROC AUC |
| --- | ---: |
| Hand-written rule: late payments + credit card use | 0.699 |
| **Deep Netts model** | **0.766** |
| Best possible (the hidden rule itself) | 0.773 |

The hand-written rule is the kind of score a person could set up without machine learning, and the best of the simple
rules we tried. Because the outcomes are random draws, even the hidden rule cannot do better than 0.773, so that is the
upper bound for any model. Of the gap between the hand-written rule and that bound, the network closes 91 %, having
learned the rule from examples alone.

During training, Deep Netts also logs a `TrainAccuracy` of about 0.53. It counts right and wrong class choices, which
says little here: the model is used for its probability, not for a yes-or-no answer, and with 90 % of the loans repaid,
a model that always answered "repaid" would look accurate while being useless. The table and the ROC AUC above are the
measures that matter.

When the predicted and the actual share are close in every band, the probabilities can be read as probabilities: of
100 applications scored at about 15 %, about 15 default. These are results on synthetic data. They demonstrate the
workflow, not real-world performance.

## Why run the model inside the service

The trainer also measures what the model costs at run time:

| Measure | Value |
| --- | ---: |
| Model file `risk-model.dnet` | 11.5 KB |
| Training on 7,500 applications | about 2 seconds, one CPU thread |
| One prediction, after JVM warm-up | about 1.4 microseconds |
| 2,500 predictions in a row | 3.4 ms |

Because the network runs in the same JVM as the Kafka consumer, a prediction is a method call: no request to a separate
model server, no serialization between Java and another language, and no second service that has to be deployed,
monitored and kept running. The model is a small file that ships with the service, so scaling out means starting
another instance with the same consumer group: each instance loads its own copy and Kafka splits the partitions
between them.

At about a microsecond and a half per application, the model is never the slow part of the pipeline; reading from and
writing to Kafka takes far longer. The scoring service also logs the time of each prediction, so you can watch this
in the live demo. The first prediction takes a few milliseconds while the JVM loads the classes. The next ones take
tens of microseconds. Only after a few thousand predictions has the JVM compiled the code to machine code and a
prediction takes the microsecond and a half that the trainer measures. With one or two applications per second, that
point comes after a while; either way, the model stays a small part of the time each message spends in the
pipeline.

Timings depend on the machine; these were measured on a laptop.

## Project structure

```text
.
├── README.md
├── docker-compose.yml           Kafka 4.3.2 in Docker
├── docs/images/                 Diagrams
├── pom.xml
├── risk-model.dnet              Trained model
└── src/main/java/com/example/riskscoring/minimal/
    ├── domain/                  LoanApplication, LabeledLoan, RiskScore, RiskBand
    ├── data/                    LoanGenerator: synthetic applications and outcomes
    ├── features/                TensorEncoder, LoanApplicationEncoder: application → tensor
    ├── model/                   RiskModelTrainer (train, save, evaluate), RiskModel (load, score, band)
    ├── producer/                LoanProducer: applications → Kafka
    └── scoring/                 RiskScoringService: Kafka → model → Kafka
```

The same `LoanApplicationEncoder` turns applications into tensors during training and in the live service, so the
network always receives its inputs in the same order and scale.

## Customization

- **Risk bands:** change `MEDIUM_RISK_FROM` and `HIGH_RISK_FROM` in `RiskModel`. No retraining is needed. Choose the
  limits with the people who own the credit policy.
- **Risk behaviour:** edit `LoanGenerator.defaultProbability`, then retrain.
- **Inputs:** add the field to `LoanApplication` (and to its two checks), encode it in `LoanApplicationEncoder` and add
  its name to `FEATURE_NAMES`, then retrain.
- **Real data:** replace `LoanGenerator.generate` with code that returns `LabeledLoan` records from past loans whose
  outcome is known. Only data known at the moment of application may be used as an input.

After a change to the inputs, the data or the network, run `RiskModelTrainer` again so that `risk-model.dnet` matches
the code.

## Scope and limitations

This is a minimal proof of concept for Java-native neural network inference in an event-driven system.

- **Synthetic data.** The outcomes come from an invented rule, not from real lending data, so the model says nothing
  about real applicants. Real credit data is messier, changes over time and is subject to regulation.
- **A score, not a decision.** The example estimates risk and groups it into bands. Approving or declining a loan,
  explaining the decision to the applicant and checking the model for unfair treatment are outside its scope.
- **Minimal infrastructure.** One local broker, no security, no delivery guarantees beyond the Kafka defaults and no
  monitoring. A production service would need all of them.

## Related examples

- [Kafka Fraud Detection](https://github.com/deepnetts/kafka-fraud-detection): the same architecture, scoring each
  card payment for fraud.
- [Kafka Transaction Routing](https://github.com/deepnetts/kafka-transaction-routing): the same architecture,
  choosing the best payment processor for each payment.
