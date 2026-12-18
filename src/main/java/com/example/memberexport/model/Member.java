package com.example.memberexport.model;

import java.time.LocalDate;

public record Member(
        Long id,
        String firstName,
        String lastName,
        LocalDate dateOfBirth,
        String gender
) {
}
