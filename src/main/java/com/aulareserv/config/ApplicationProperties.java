package com.aulareserv.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Properties specific to Aula Reserv.
 * <p>
 * Properties are configured in the {@code application.yml} file and bound to environment variables
 * following Twelve-Factor Factor III.
 */
@ConfigurationProperties(prefix = "application", ignoreUnknownFields = false)
public class ApplicationProperties {

    private final Liquibase liquibase = new Liquibase();

    private final Reservation reservation = new Reservation();

    // jhipster-needle-application-properties-property

    public Liquibase getLiquibase() {
        return liquibase;
    }

    public Reservation getReservation() {
        return reservation;
    }

    // jhipster-needle-application-properties-property-getter

    public static class Liquibase {

        private Boolean asyncStart = true;

        public Boolean getAsyncStart() {
            return asyncStart;
        }

        public void setAsyncStart(Boolean asyncStart) {
            this.asyncStart = asyncStart;
        }
    }

    /**
     * Externalized business rule parameters for AulaReserv reservations (ADR-03, ADR-09).
     */
    public static class Reservation {

        private String timezone = "America/Argentina/Buenos_Aires";
        private int openingHour = 8;
        private int closingHour = 21;
        private int studentMaxActiveReservations = 2;
        private int studentMaxAdvanceDays = 7;
        private int professorMaxActiveReservations = 5;
        private int professorMaxAdvanceDays = 30;

        public String getTimezone() {
            return timezone;
        }

        public void setTimezone(String timezone) {
            this.timezone = timezone;
        }

        public int getOpeningHour() {
            return openingHour;
        }

        public void setOpeningHour(int openingHour) {
            this.openingHour = openingHour;
        }

        public int getClosingHour() {
            return closingHour;
        }

        public void setClosingHour(int closingHour) {
            this.closingHour = closingHour;
        }

        public int getStudentMaxActiveReservations() {
            return studentMaxActiveReservations;
        }

        public void setStudentMaxActiveReservations(int studentMaxActiveReservations) {
            this.studentMaxActiveReservations = studentMaxActiveReservations;
        }

        public int getStudentMaxAdvanceDays() {
            return studentMaxAdvanceDays;
        }

        public void setStudentMaxAdvanceDays(int studentMaxAdvanceDays) {
            this.studentMaxAdvanceDays = studentMaxAdvanceDays;
        }

        public int getProfessorMaxActiveReservations() {
            return professorMaxActiveReservations;
        }

        public void setProfessorMaxActiveReservations(int professorMaxActiveReservations) {
            this.professorMaxActiveReservations = professorMaxActiveReservations;
        }

        public int getProfessorMaxAdvanceDays() {
            return professorMaxAdvanceDays;
        }

        public void setProfessorMaxAdvanceDays(int professorMaxAdvanceDays) {
            this.professorMaxAdvanceDays = professorMaxAdvanceDays;
        }
    }
    // jhipster-needle-application-properties-property-class
}
