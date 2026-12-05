-- Comissão paga significa que a parcela do pedido foi paga: acerta as que já estavam pagas.
UPDATE parcela pa
    JOIN comissao c ON c.fk_parcela = pa.id_parcela
SET pa.status_parcela = 'PAGO',
    pa.data_pagamento = COALESCE(pa.data_pagamento, c.data_pagamento)
WHERE c.status_comissao = 'PAGA'
  AND pa.status_parcela <> 'CANCELADO';

-- Comissão cancelada cancela a parcela do pedido.
UPDATE parcela pa
    JOIN comissao c ON c.fk_parcela = pa.id_parcela
SET pa.status_parcela = 'CANCELADO',
    pa.data_pagamento = NULL
WHERE c.status_comissao = 'CANCELADA';

-- Só um ADMIN altera outro ADMIN: bancos antigos criaram o Janderson como financeiro e ficariam sem nenhum.
UPDATE usuario
SET fk_role = (SELECT role_id FROM roles WHERE role = 'ADMIN' LIMIT 1)
WHERE email = 'janderson@tndbrasil.com.br';
