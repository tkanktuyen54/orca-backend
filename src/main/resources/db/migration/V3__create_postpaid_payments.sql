CREATE TABLE postpaid_supplier (
    id BIGINT NOT NULL PRIMARY KEY,
    code VARCHAR(30) NOT NULL,
    name VARCHAR(200) NOT NULL,
    branch_code VARCHAR(12) NOT NULL,
    supplier_type VARCHAR(20) NOT NULL,
    payment_method VARCHAR(20) NOT NULL,
    deposit_amount BIGINT,
    payment_term_basis VARCHAR(20),
    payment_term_days INT,
    ledger_version INT NOT NULL DEFAULT 1,
    CONSTRAINT postpaid_supplier_code UNIQUE (code),
    CONSTRAINT postpaid_supplier_type CHECK (supplier_type IN ('purchase', 'external-supply')),
    CONSTRAINT postpaid_supplier_method CHECK (payment_method IN ('postpaid', 'prepaid')),
    CONSTRAINT postpaid_supplier_deposit CHECK (deposit_amount IS NULL OR deposit_amount > 0),
    CONSTRAINT postpaid_supplier_basis CHECK (payment_term_basis IS NULL
        OR payment_term_basis IN ('monthEnd', 'closingDate', 'invoiceDate')),
    CONSTRAINT postpaid_supplier_days CHECK (payment_term_days IS NULL OR payment_term_days >= 0),
    CONSTRAINT postpaid_supplier_ledger_version CHECK (ledger_version >= 1)
);

CREATE TABLE postpaid_employee (
    id BIGINT NOT NULL PRIMARY KEY,
    code VARCHAR(30) NOT NULL,
    full_name VARCHAR(200) NOT NULL,
    avatar_url VARCHAR(500),
    CONSTRAINT postpaid_employee_code UNIQUE (code)
);

CREATE TABLE postpaid_period (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    supplier_id BIGINT NOT NULL,
    flow VARCHAR(20) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    period_month CHAR(7) NOT NULL,
    total_amount BIGINT NOT NULL,
    due_date DATE NOT NULL,
    payment_term_basis VARCHAR(20) NOT NULL,
    payment_term_days INT NOT NULL,
    invoice_date DATE,
    closed_by BIGINT NOT NULL,
    closed_at DATETIME(6) NOT NULL,
    updated_by BIGINT,
    updated_at DATETIME(6),
    version INT NOT NULL DEFAULT 1,
    CONSTRAINT postpaid_period_supplier FOREIGN KEY (supplier_id) REFERENCES postpaid_supplier (id),
    CONSTRAINT postpaid_period_start UNIQUE (supplier_id, start_date),
    CONSTRAINT postpaid_period_dates CHECK (start_date <= end_date),
    CONSTRAINT postpaid_period_total CHECK (total_amount > 0),
    CONSTRAINT postpaid_period_basis CHECK (payment_term_basis IN ('monthEnd', 'closingDate', 'invoiceDate')),
    CONSTRAINT postpaid_period_days CHECK (payment_term_days >= 0),
    CONSTRAINT postpaid_period_updated CHECK ((updated_by IS NULL) = (updated_at IS NULL)),
    CONSTRAINT postpaid_period_version CHECK (version >= 1),
    INDEX postpaid_period_ledger (supplier_id, end_date, id)
);

CREATE TABLE postpaid_purchase_order (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    supplier_id BIGINT NOT NULL,
    code VARCHAR(30) NOT NULL,
    ordered_at DATETIME(6) NOT NULL,
    responsible_id BIGINT NOT NULL,
    amount BIGINT NOT NULL,
    period_id BIGINT,
    CONSTRAINT postpaid_po_code UNIQUE (code),
    CONSTRAINT postpaid_po_supplier FOREIGN KEY (supplier_id) REFERENCES postpaid_supplier (id),
    CONSTRAINT postpaid_po_responsible FOREIGN KEY (responsible_id) REFERENCES postpaid_employee (id),
    CONSTRAINT postpaid_po_period FOREIGN KEY (period_id) REFERENCES postpaid_period (id),
    CONSTRAINT postpaid_po_amount CHECK (amount > 0),
    INDEX postpaid_po_ledger (supplier_id, period_id, ordered_at, id),
    INDEX postpaid_po_period_order (period_id, ordered_at, code)
);

CREATE TABLE postpaid_payment (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    period_id BIGINT NOT NULL,
    payment_no INT NOT NULL,
    payment_type VARCHAR(10) NOT NULL,
    amount BIGINT NOT NULL,
    paid_at DATETIME(6) NOT NULL,
    recorded_by BIGINT NOT NULL,
    recorded_at DATETIME(6) NOT NULL,
    updated_by BIGINT,
    updated_at DATETIME(6),
    CONSTRAINT postpaid_payment_period FOREIGN KEY (period_id) REFERENCES postpaid_period (id),
    CONSTRAINT postpaid_payment_no UNIQUE (period_id, payment_no),
    CONSTRAINT postpaid_payment_no_positive CHECK (payment_no >= 1),
    CONSTRAINT postpaid_payment_type CHECK (payment_type IN ('partial', 'full')),
    CONSTRAINT postpaid_payment_amount CHECK (amount > 0),
    CONSTRAINT postpaid_payment_updated CHECK ((updated_by IS NULL) = (updated_at IS NULL))
);

CREATE TABLE postpaid_document (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    owner_id BIGINT NOT NULL,
    period_id BIGINT,
    file_name VARCHAR(255) NOT NULL,
    content_type VARCHAR(100) NOT NULL,
    file_size BIGINT NOT NULL,
    content_bytes MEDIUMBLOB NOT NULL,
    uploaded_at DATETIME(6) NOT NULL,
    CONSTRAINT postpaid_document_period FOREIGN KEY (period_id) REFERENCES postpaid_period (id),
    CONSTRAINT postpaid_document_size CHECK (file_size > 0),
    INDEX postpaid_document_list (period_id, uploaded_at, id),
    INDEX postpaid_document_owner (owner_id, period_id, uploaded_at)
);

CREATE TABLE postpaid_activity (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    period_id BIGINT NOT NULL,
    action_name VARCHAR(20) NOT NULL,
    content VARCHAR(500) NOT NULL,
    actor_id BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    start_date DATE NOT NULL,
    end_date DATE NOT NULL,
    payment_no INT,
    amount BIGINT,
    CONSTRAINT postpaid_activity_period FOREIGN KEY (period_id) REFERENCES postpaid_period (id),
    CONSTRAINT postpaid_activity_action CHECK (action_name IN ('close', 'updateClosing', 'recordPayment', 'updatePayment')),
    INDEX postpaid_activity_history (period_id, occurred_at, id)
);

CREATE TABLE postpaid_notification (
    id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    recipient_id BIGINT NOT NULL,
    action_name VARCHAR(20) NOT NULL,
    content VARCHAR(500) NOT NULL,
    supplier_id BIGINT NOT NULL,
    period_id BIGINT NOT NULL,
    actor_id BIGINT NOT NULL,
    is_read BOOLEAN NOT NULL DEFAULT FALSE,
    created_at DATETIME(6) NOT NULL,
    CONSTRAINT postpaid_notification_supplier FOREIGN KEY (supplier_id) REFERENCES postpaid_supplier (id),
    CONSTRAINT postpaid_notification_period FOREIGN KEY (period_id) REFERENCES postpaid_period (id),
    CONSTRAINT postpaid_notification_action CHECK (action_name IN ('close', 'updateClosing', 'recordPayment', 'updatePayment')),
    INDEX postpaid_notification_inbox (recipient_id, created_at, id)
);
