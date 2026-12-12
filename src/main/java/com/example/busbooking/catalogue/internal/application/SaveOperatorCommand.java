package com.example.busbooking.catalogue.internal.application;

import com.example.busbooking.catalogue.internal.domain.OperatorStatus;



public record SaveOperatorCommand(String name, String address, String phone, String email,
                                  OperatorStatus status) {
}
