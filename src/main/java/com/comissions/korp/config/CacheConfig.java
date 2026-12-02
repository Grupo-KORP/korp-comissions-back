package com.comissions.korp.config;

import com.comissions.korp.DTO.HomeVendedorDTO.FiltroStatusVenda;
import com.comissions.korp.DTO.HomeVendedorDTO.HomeVendedorPainelDTO;
import com.comissions.korp.DTO.HomeFinanceiroDTO.EvolucaoVendasMesDTO;
import com.comissions.korp.DTO.HomeFinanceiroDTO.PedidoRecenteDTO;
import com.comissions.korp.DTO.HomeFinanceiroDTO.RankingVendedorDTO;
import com.comissions.korp.DTO.HomeFinanceiroDTO.ResumoFinanceiroDTO;
import com.comissions.korp.service.financeiro.PeriodoFinanceiro;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.cache.autoconfigure.RedisCacheManagerBuilderCustomizer;
import org.springframework.cache.Cache;
import org.springframework.cache.annotation.CachingConfigurer;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.cache.interceptor.CacheErrorHandler;
import org.springframework.cache.interceptor.KeyGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.redis.cache.BatchStrategies;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.data.redis.serializer.RedisSerializationContext.SerializationPair;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;

/**
 * Cache dos painéis do vendedor e financeiro no Redis (padrão cache-aside, via anotações do Spring).
 *
 * <ul>
 *   <li>Leitura: {@code @Cacheable} em HomeVendedorService.buscarPainel. Hit devolve o JSON guardado;
 *   miss consulta o MySQL e guarda o resultado.</li>
 *   <li>Escrita: os métodos que mudam pedidos, itens ou comissões chamam PainelVendedorCache, que apaga
 *   o cache depois do commit; a próxima leitura recalcula.</li>
 *   <li>TTL: cada chave expira sozinha (padrão 10 min), uma rede de segurança para dados que o cache
 *   não acompanha, como o nome do cliente.</li>
 * </ul>
 * Chaves no Redis do vendedor usam vendedor/período/dia/filtro/página; as do painel financeiro usam
 * período e os filtros de cada bloco.
 * Nos testes o cache é em memória ({@code spring.cache.type=simple}) e esta configuração do Redis não é usada.
 */
@Configuration
@EnableCaching
public class CacheConfig implements CachingConfigurer {

    public static final String PAINEL_VENDEDOR = "painelVendedor";
    public static final String CHAVE_PAINEL_VENDEDOR = "chavePainelVendedor";
    public static final String PAINEL_FINANCEIRO_RESUMO = "painelFinanceiroResumo";
    public static final String PAINEL_FINANCEIRO_EVOLUCAO = "painelFinanceiroEvolucao";
    public static final String PAINEL_FINANCEIRO_RANKING = "painelFinanceiroRanking";
    public static final String PAINEL_FINANCEIRO_PEDIDOS = "painelFinanceiroPedidos";
    public static final String CHAVE_PAINEL_FINANCEIRO = "chavePainelFinanceiro";

    private static final Logger log = LoggerFactory.getLogger(CacheConfig.class);

    /**
     * Ajusta o gerenciador de cache do Redis que o Spring Boot cria:
     * prefixo "korp:", valores em JSON, TTL do painel e limpeza com SCAN.
     */
    @Bean
    public RedisCacheManagerBuilderCustomizer configuracaoDoRedis(
            RedisConnectionFactory conexao,
            JsonMapper jsonMapper,
            @Value("${korp.cache.painel-vendedor.ttl:10m}") Duration ttlPainelVendedor,
            @Value("${korp.cache.painel-financeiro.ttl:10m}") Duration ttlPainelFinanceiro,
            // Os testes usam outro prefixo para nunca misturar dados de teste com os da aplicação no mesmo Redis
            @Value("${korp.cache.prefixo:korp:}") String prefixo
    ) {
        JavaType evolucaoFinanceiroType = jsonMapper.getTypeFactory()
                .constructCollectionType(ArrayList.class, EvolucaoVendasMesDTO.class);
        JavaType rankingFinanceiroType = jsonMapper.getTypeFactory()
                .constructCollectionType(ArrayList.class, RankingVendedorDTO.class);

        return builder -> builder
                // SCAN em vez de KEYS ao limpar o cache: não trava o Redis quando há muitas chaves
                .cacheWriter(RedisCacheWriter.nonLockingRedisCacheWriter(conexao, BatchStrategies.scan(100)))
                // Gravação e limpeza do cache só acontecem depois do commit da transação
                .transactionAware()
                .withCacheConfiguration(PAINEL_VENDEDOR, configuracaoCache(prefixo, ttlPainelVendedor,
                        jsonMapper.getTypeFactory().constructType(HomeVendedorPainelDTO.class), jsonMapper))
                .withCacheConfiguration(PAINEL_FINANCEIRO_RESUMO, configuracaoCache(prefixo, ttlPainelFinanceiro,
                        jsonMapper.getTypeFactory().constructType(ResumoFinanceiroDTO.class), jsonMapper))
                .withCacheConfiguration(PAINEL_FINANCEIRO_EVOLUCAO,
                        configuracaoCache(prefixo, ttlPainelFinanceiro, evolucaoFinanceiroType, jsonMapper))
                .withCacheConfiguration(PAINEL_FINANCEIRO_RANKING,
                        configuracaoCache(prefixo, ttlPainelFinanceiro, rankingFinanceiroType, jsonMapper))
                .withCacheConfiguration(PAINEL_FINANCEIRO_PEDIDOS,
                        configuracaoCachePedidos(prefixo, ttlPainelFinanceiro, jsonMapper));
    }

    private RedisCacheConfiguration configuracaoCache(
            String prefixo,
            Duration ttl,
            JavaType tipoValor,
            JsonMapper jsonMapper
    ) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith(prefixo)
                .entryTtl(ttl)
                .disableCachingNullValues()
                .serializeValuesWith(SerializationPair.fromSerializer(
                        new JacksonJsonRedisSerializer<>(jsonMapper, tipoValor)));
    }

    private RedisCacheConfiguration configuracaoCachePedidos(
            String prefixo,
            Duration ttl,
            JsonMapper jsonMapper
    ) {
        return RedisCacheConfiguration.defaultCacheConfig()
                .prefixCacheNameWith(prefixo)
                .entryTtl(ttl)
                .disableCachingNullValues()
                .serializeValuesWith(SerializationPair.fromSerializer(new PaginaPedidosRedisSerializer(jsonMapper)));
    }

    /** Serializa a página em JSON e a reconstrói sem adicionar um DTO ou serviço só para o cache. */
    private static final class PaginaPedidosRedisSerializer implements RedisSerializer<Page<PedidoRecenteDTO>> {

        private static final Sort ORDENACAO = Sort.by(Sort.Direction.DESC, "dataPedido", "idPedido");

        private final JsonMapper jsonMapper;
        private final JacksonJsonRedisSerializer<ArrayList<PedidoRecenteDTO>> conteudoSerializer;

        private PaginaPedidosRedisSerializer(JsonMapper jsonMapper) {
            this.jsonMapper = jsonMapper;
            JavaType tipoConteudo = jsonMapper.getTypeFactory()
                    .constructCollectionType(ArrayList.class, PedidoRecenteDTO.class);
            this.conteudoSerializer = new JacksonJsonRedisSerializer<>(jsonMapper, tipoConteudo);
        }

        @Override
        public byte[] serialize(Page<PedidoRecenteDTO> pagina) throws SerializationException {
            if (pagina == null) {
                return new byte[0];
            }
            try {
                ObjectNode json = jsonMapper.createObjectNode();
                json.set("content", jsonMapper.valueToTree(pagina.getContent()));
                json.put("number", pagina.getNumber());
                json.put("size", pagina.getSize());
                json.put("totalElements", pagina.getTotalElements());
                return jsonMapper.writeValueAsBytes(json);
            } catch (JacksonException erro) {
                throw new SerializationException("Não foi possível serializar a página financeira.", erro);
            }
        }

        @Override
        public Page<PedidoRecenteDTO> deserialize(byte[] bytes) throws SerializationException {
            if (bytes == null || bytes.length == 0) {
                return null;
            }
            try {
                JsonNode json = jsonMapper.readTree(bytes);
                byte[] contentBytes = jsonMapper.writeValueAsBytes(json.get("content"));
                List<PedidoRecenteDTO> content = conteudoSerializer.deserialize(contentBytes);
                Pageable pageable = PageRequest.of(
                        json.get("number").asInt(),
                        json.get("size").asInt(),
                        ORDENACAO
                );
                return new PageImpl<>(content, pageable, json.get("totalElements").asLong());
            } catch (JacksonException erro) {
                throw new SerializationException("Não foi possível desserializar a página financeira.", erro);
            }
        }
    }

    /**
     * Chave do painel: vendedor + período + dia + filtro + página. Sem ano/mês na URL, o painel é do mês
     * atual, então a chave usa o mês atual (e não "null"): ao virar o mês, a chave muda sozinha.
     * Parâmetros na ordem de HomeVendedorService.buscarPainel(idVendedor, ano, mes, dia, filtro, pageable).
     */
    @Bean(CHAVE_PAINEL_VENDEDOR)
    public KeyGenerator chavePainelVendedor() {
        return (alvo, metodo, parametros) -> {
            LocalDate hoje = LocalDate.now();
            Integer ano = parametros[1] != null ? (Integer) parametros[1] : hoje.getYear();
            Integer mes = parametros[2] != null ? (Integer) parametros[2] : hoje.getMonthValue();
            Integer dia = (Integer) parametros[3];
            FiltroStatusVenda filtro = (FiltroStatusVenda) parametros[4];
            Pageable pagina = (Pageable) parametros[5];
            return parametros[0] + ":" + ano + "-" + mes + ":" + (dia == null ? "mes" : "dia" + dia)
                    + ":" + filtro + ":p" + pagina.getPageNumber() + ":s" + pagina.getPageSize();
        };
    }

    /** Chaves estáveis pelo mês resolvido e pelos filtros/página de cada bloco financeiro. */
    @Bean(CHAVE_PAINEL_FINANCEIRO)
    public KeyGenerator chavePainelFinanceiro() {
        return (alvo, metodo, parametros) -> {
            PeriodoFinanceiro periodo = (PeriodoFinanceiro) parametros[0];
            StringBuilder chave = new StringBuilder(periodo.referencia().toString());
            for (int indice = 1; indice < parametros.length; indice++) {
                Object parametro = parametros[indice];
                if ("buscarRanking".equals(metodo.getName()) && indice == 1) {
                    int limite = parametro == null ? 5 : Math.min(Math.max((Integer) parametro, 1), 50);
                    chave.append(":limite=").append(limite);
                } else {
                    chave.append(':').append(parametro);
                }
            }
            return chave.toString();
        };
    }

    /**
     * Se o Redis cair ou falhar, o painel continua funcionando: o erro vai para o log e a consulta segue
     * direto para o banco (como se fosse um cache miss), em vez de virar erro 500 para o vendedor.
     */
    @Override
    public CacheErrorHandler errorHandler() {
        return new CacheErrorHandler() {
            @Override
            public void handleCacheGetError(RuntimeException erro, Cache cache, Object chave) {
                log.warn("Cache indisponível ao ler {} [{}]; consultando o banco. Causa: {}", cache.getName(), chave, erro.getMessage());
            }

            @Override
            public void handleCachePutError(RuntimeException erro, Cache cache, Object chave, Object valor) {
                log.warn("Cache indisponível ao gravar {} [{}]. Causa: {}", cache.getName(), chave, erro.getMessage());
            }

            @Override
            public void handleCacheEvictError(RuntimeException erro, Cache cache, Object chave) {
                log.warn("Cache indisponível ao apagar {} [{}]; o dado antigo expira pelo TTL. Causa: {}", cache.getName(), chave, erro.getMessage());
            }

            @Override
            public void handleCacheClearError(RuntimeException erro, Cache cache) {
                log.warn("Cache indisponível ao limpar {}; os dados antigos expiram pelo TTL. Causa: {}", cache.getName(), erro.getMessage());
            }
        };
    }
}
