package io.flowset.control.service.cmmn;

import io.flowset.control.entity.cmmn.CaseDefinitionData;
import io.flowset.control.entity.cmmn.CaseDefinitionFilter;
import io.flowset.control.entity.cmmn.CmmnDeploymentData;
import io.flowset.control.security.SecuredEntityLoad;
import org.jspecify.annotations.Nullable;

import java.util.Collection;
import java.util.List;

/**
 * Provides methods to manage case definitions and their versions in the BPM engine.
 */
public interface CaseDefinitionService {

    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    List<CaseDefinitionData> findLatestVersions();

    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    List<CaseDefinitionData> findAll(CaseDefinitionLoadContext context);

    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    long getCount(@Nullable CaseDefinitionFilter filter);

    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    List<CaseDefinitionData> findAllByKey(String caseDefinitionKey);

    @Nullable
    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    CaseDefinitionData getById(String caseDefinitionId);

    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    String getCmmnXml(String caseDefinitionId);

    @Nullable
    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    byte[] getDiagramImage(String caseDefinitionId);

    @Nullable
    @SecuredEntityLoad(entityClass = CmmnDeploymentData.class)
    CmmnDeploymentData getCmmnDeployment(String cmmnDeploymentId);

    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    long getCaseInstanceCount(String caseDefinitionId);

    @SecuredEntityLoad(entityClass = CaseDefinitionData.class)
    List<CaseDefinitionData> findAllByIds(Collection<String> ids);
}