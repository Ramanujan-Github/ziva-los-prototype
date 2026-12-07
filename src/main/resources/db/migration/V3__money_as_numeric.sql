-- Money must be exact: switch from floating point to fixed-point decimals
ALTER TABLE application
    ALTER COLUMN income         TYPE NUMERIC(15,2),
    ALTER COLUMN existing_emi   TYPE NUMERIC(15,2),
    ALTER COLUMN property_value TYPE NUMERIC(15,2),
    ALTER COLUMN loan_amount    TYPE NUMERIC(15,2);