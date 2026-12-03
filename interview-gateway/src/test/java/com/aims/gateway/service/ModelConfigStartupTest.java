package com.aims.gateway.service;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

import com.aims.ai.config.AiModelProperties;
import com.aims.ai.config.ModelHandleFactory;
import com.aims.ai.router.ModelRouter;
import com.aims.ai.router.ModelTier;
import com.aims.infra.persistence.entity.AiProviderConfigEntity;
import com.aims.infra.persistence.service.AiModelConfigStore;
import com.aims.infra.security.ApiKeyCrypto;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.boot.DefaultApplicationArguments;

class ModelConfigStartupTest {
    private AiModelProperties base() {
        return new AiModelProperties(
                ModelTier.ECONOMY,
                Map.of(
                        "deepseek",
                        new AiModelProperties.ProviderConfig(
                                "https://provider.invalid", "NOT_CONFIGURED", null, 2)),
                Map.of(
                        ModelTier.ECONOMY,
                        new AiModelProperties.TierConfig(
                                "deepseek", "test-model", 0.2, 1024, null, null, null, null)),
                Map.of(),
                null);
    }

    @Test
    void startupRestoresEncryptedDatabaseKeyWithoutWritingConfiguration() {
        AiModelConfigStore store = mock(AiModelConfigStore.class);
        ModelRouter router = mock(ModelRouter.class);
        ApiKeyCrypto crypto = mock(ApiKeyCrypto.class);
        AiProviderConfigEntity db = new AiProviderConfigEntity();
        db.setName("deepseek");
        db.setApiKeyEnc("encrypted-test-value");
        when(store.listProviders()).thenReturn(List.of(db));
        when(store.listTiers()).thenReturn(List.of());
        when(crypto.decrypt("encrypted-test-value")).thenReturn("restored-test-key");
        ModelConfigService service =
                new ModelConfigService(
                        base(), store, router, mock(ModelHandleFactory.class), crypto);
        service.run(new DefaultApplicationArguments());
        ArgumentCaptor<AiModelProperties> captured =
                ArgumentCaptor.forClass(AiModelProperties.class);
        verify(router).refresh(captured.capture());
        assertEquals(
                "restored-test-key",
                captured.getValue().providers().get("deepseek").effectiveApiKey());
        verify(store).listProviders();
        verify(store).listTiers();
        verifyNoMoreInteractions(store);
    }

    @Test
    void emptyDatabaseRetainsYamlConfiguration() {
        AiModelConfigStore store = mock(AiModelConfigStore.class);
        ModelRouter router = mock(ModelRouter.class);
        when(store.listProviders()).thenReturn(List.of());
        when(store.listTiers()).thenReturn(List.of());
        ModelConfigService service =
                new ModelConfigService(
                        base(),
                        store,
                        router,
                        mock(ModelHandleFactory.class),
                        mock(ApiKeyCrypto.class));
        service.run(new DefaultApplicationArguments());
        ArgumentCaptor<AiModelProperties> captured =
                ArgumentCaptor.forClass(AiModelProperties.class);
        verify(router).refresh(captured.capture());
        assertEquals(
                "NOT_CONFIGURED",
                captured.getValue().providers().get("deepseek").effectiveApiKey());
    }
}
