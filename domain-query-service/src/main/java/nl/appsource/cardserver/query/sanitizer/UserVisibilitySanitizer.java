package nl.appsource.cardserver.query.sanitizer;

import nl.appsource.cardserver.contracts.model.PublicUserDto;
import nl.appsource.cardserver.contracts.model.UserDto;
import nl.appsource.cardserver.documents.entity.User;
import nl.appsource.cardserver.documents.mapper.UserDocumentMapper;
import org.springframework.stereotype.Component;

@Component
public class UserVisibilitySanitizer {

    public UserDto toSelf(final User user) {
        return UserDocumentMapper.toDto(user);
    }

    public PublicUserDto toPublic(final User user) {
        return UserDocumentMapper.toPublicDto(user);
    }
}
