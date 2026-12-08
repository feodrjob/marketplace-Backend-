# Infrastructure слой модуля commerce

`persistence/entity` и `persistence/repository` описывают схему `commerce`.
Вызов Catalog `POST /internal/products/validate-batch` подключается здесь, не в domain.
