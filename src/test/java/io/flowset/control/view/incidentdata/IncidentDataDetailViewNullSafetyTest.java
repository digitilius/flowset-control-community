/*
 * Copyright (c) Haulmont 2026. All Rights Reserved.
 * Use is subject to license terms.
 */

package io.flowset.control.view.incidentdata;

import io.flowset.control.entity.incident.IncidentData;
import io.flowset.control.service.incident.IncidentService;
import io.jmix.flowui.component.textfield.TypedTextField;
import io.jmix.flowui.kit.component.button.JmixButton;
import io.jmix.flowui.view.MessageBundle;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class IncidentDataDetailViewNullSafetyTest {

    private final IncidentService incidentService = mock(IncidentService.class);
    private final MessageBundle messageBundle = mock(MessageBundle.class);
    private IncidentsDetailViewUnderTest view;

    @BeforeEach
    void setUp() {
        view = new IncidentsDetailViewUnderTest();
        view.incidentService = incidentService;
        view.messageBundle = messageBundle;
        view.viewCauseIncidentBtn = mock(JmixButton.class);
        view.viewRootCauseIncidentBtn = mock(JmixButton.class);
        view.causeIncidentIdField = mock(TypedTextField.class);
        view.rootCauseIncidentIdField = mock(TypedTextField.class);
        view.processDefinitionIdField = mock(TypedTextField.class);
        when(messageBundle.getMessage("withoutProcessLabel")).thenReturn("without process");
    }

    @Test
    @DisplayName("Blank cause incident id hides view button and clears field without loading related incident")
    void givenBlankCauseIncidentId_whenInitCauseIncidentFields_thenFieldEmptyAndNoLookup() {
        view.setEditedEntity(incident("current", null, null));

        view.initCauseIncidentFields();

        verify(view.viewCauseIncidentBtn).setVisible(false);
        verify(view.causeIncidentIdField).setValue("");
        verifyNoInteractions(incidentService);
    }

    @Test
    @DisplayName("Blank root cause incident id hides view button and clears field without loading related incident")
    void givenBlankRootCauseIncidentId_whenInitRootCauseIncidentFields_thenFieldEmptyAndNoLookup() {
        view.setEditedEntity(incident("current", null, null));

        view.initRootCauseIncidentFields();

        verify(view.viewRootCauseIncidentBtn).setVisible(false);
        verify(view.rootCauseIncidentIdField).setValue("");
        verifyNoInteractions(incidentService);
    }

    @Test
    @DisplayName("getRelatedIncidentFieldLabel returns empty string for blank id without incident lookup")
    void givenBlankRelatedId_whenGetRelatedIncidentFieldLabel_thenEmptyAndNoLookup() {
        assertThat(view.getRelatedIncidentFieldLabel(null)).isEmpty();
        assertThat(view.getRelatedIncidentFieldLabel("")).isEmpty();
        verify(incidentService, never()).findRuntimeIncidentById(anyString());
    }

    private static IncidentData incident(String id, String causeId, String rootCauseId) {
        IncidentData incident = new IncidentData();
        incident.setIncidentId(id);
        incident.setCauseIncidentId(causeId);
        incident.setRootCauseIncidentId(rootCauseId);
        return incident;
    }

    private static final class IncidentsDetailViewUnderTest extends IncidentDataDetailView {

        private IncidentData editedEntity;

        void setEditedEntity(IncidentData editedEntity) {
            this.editedEntity = editedEntity;
        }

        @Override
        public IncidentData getEditedEntity() {
            return editedEntity;
        }

        @Override
        protected void initActions() {
            // not under test
        }
    }
}