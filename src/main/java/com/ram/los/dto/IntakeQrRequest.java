package com.ram.los.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 'faceMatched': the officer compared the customer with the photo. A valid QR doesn't prove who holds the card. */
public record IntakeQrRequest(@NotBlank @Size(max = 10000) String qrText, boolean faceMatched) {}
