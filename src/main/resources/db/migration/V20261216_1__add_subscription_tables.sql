CREATE TABLE subscription_plan_tb (
    id            BIGINT                     NOT NULL AUTO_INCREMENT,
    code          VARCHAR(50)                NOT NULL,
    currency      VARCHAR(3)                 NOT NULL,
    monthly_price DECIMAL(12,2)              NOT NULL,
    name          VARCHAR(255)               NOT NULL,
    status        ENUM ('ACTIVE','INACTIVE') NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_subscription_plan_code UNIQUE (code)
) ENGINE = InnoDB;

CREATE TABLE billing_key_tb (
    id                  BIGINT                    NOT NULL AUTO_INCREMENT,
    method_label        VARCHAR(100)              NOT NULL,
    portone_billing_key VARCHAR(255)              NOT NULL,
    status              ENUM ('ACTIVE','DELETED') NOT NULL,
    organization_id     BIGINT                    NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_billing_key_portone UNIQUE (portone_billing_key),
    CONSTRAINT fk_billing_key_organization FOREIGN KEY (organization_id) REFERENCES organization_tb (id)
) ENGINE = InnoDB;

CREATE TABLE subscription_tb (
    id                   BIGINT      NOT NULL AUTO_INCREMENT,
    cancel_requested_at  DATETIME(6) NULL,
    current_period_end   DATETIME(6) NULL,
    current_period_start DATETIME(6) NULL,
    next_billing_at      DATETIME(6) NULL,
    retry_count          INT         NOT NULL,
    status               ENUM ('ACTIVE','CANCELLED','CANCEL_SCHEDULED','PAST_DUE','PENDING') NOT NULL,
    billing_key_id       BIGINT      NOT NULL,
    organization_id      BIGINT      NOT NULL,
    plan_id              BIGINT      NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT fk_subscription_billing_key FOREIGN KEY (billing_key_id) REFERENCES billing_key_tb (id),
    CONSTRAINT fk_subscription_organization FOREIGN KEY (organization_id) REFERENCES organization_tb (id),
    CONSTRAINT fk_subscription_plan FOREIGN KEY (plan_id) REFERENCES subscription_plan_tb (id)
) ENGINE = InnoDB;

CREATE TABLE payment_tb (
    id                 BIGINT        NOT NULL AUTO_INCREMENT,
    amount             DECIMAL(12,2) NOT NULL,
    failure_reason     VARCHAR(255)  NULL,
    paid_at            DATETIME(6)   NULL,
    payment_id         VARCHAR(100)  NOT NULL,
    refunded_amount    DECIMAL(12,2) NOT NULL,
    refunded_at        DATETIME(6)   NULL,
    status             ENUM ('FAILED','PAID','PARTIAL_REFUNDED','READY','REFUNDED') NOT NULL,
    created_by_user_id BIGINT        NOT NULL,
    subscription_id    BIGINT        NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_payment_id UNIQUE (payment_id),
    CONSTRAINT fk_payment_created_by FOREIGN KEY (created_by_user_id) REFERENCES user_tb (id),
    CONSTRAINT fk_payment_subscription FOREIGN KEY (subscription_id) REFERENCES subscription_tb (id)
) ENGINE = InnoDB;

CREATE TABLE payment_webhook_event_tb (
    id           BIGINT       NOT NULL AUTO_INCREMENT,
    event_id     VARCHAR(100) NOT NULL,
    event_type   VARCHAR(100) NOT NULL,
    payment_id   VARCHAR(100) NULL,
    processed_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_payment_webhook_event_id UNIQUE (event_id)
) ENGINE = InnoDB;
